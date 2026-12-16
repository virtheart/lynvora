package com.virtheart.lynvora.service.impl;

import com.virtheart.lynvora.entity.dto.ApplicationEventDTO;
import com.virtheart.lynvora.entity.vo.ApplicationEventVO;
import com.virtheart.lynvora.entity.vo.ApplicationVO;
import com.virtheart.lynvora.service.ApplicationService;
import com.virtheart.lynvora.service.MembershipService;
import com.virtheart.lynvora.service.ResumeService;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 会话可调用的投递记录工具。
 *
 * <p>list_applications 只读；add_application_event、create_application、
 * link_application_resume 是真写入。写入的授权由权限层 ASK 规则承担：
 * 模型调用后整个回合暂停、弹确认卡片，用户确认后工具才执行。
 *
 * <p>工具是无状态单例，当前用户由 {@link AgentTurnContext} 注入。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentApplicationTools {

    /** 阶段中英文对照：模型可能给中文，落库必须是约定的英文码 */
    private static final Map<String, String> STAGE_CODES = Map.ofEntries(
        Map.entry("已投递", "applied"), Map.entry("投递", "applied"), Map.entry("网申", "applied"),
        Map.entry("测评", "assessment"), Map.entry("笔试", "assessment"), Map.entry("在线测评", "assessment"),
        Map.entry("面试", "interview"), Map.entry("一面", "interview"), Map.entry("二面", "interview"),
        Map.entry("三面", "interview"),
        Map.entry("意向", "intent"), Map.entry("意向书", "intent"), Map.entry("oc", "intent"),
        Map.entry("offer", "offer"), Map.entry("录用", "offer"),
        Map.entry("结束", "closed"), Map.entry("拒绝", "closed"), Map.entry("挂", "closed"),
        Map.entry("终止", "closed"));

    private static final Map<String, String> STAGE_LABELS = Map.of(
        "applied", "已投递", "assessment", "测评/笔试", "interview", "面试",
        "intent", "意向", "offer", "Offer", "closed", "已结束");

    private final ApplicationService applicationService;

    private final ResumeService resumeService;

    private final MembershipService membershipService;

    private final AgentToolErrors errors;

    @Tool(name = "list_applications",
        description = "查询当前用户全部的投递记录与进展时间线。用户问“我投了哪些岗位/进展如何/那个投递怎么样了”时先调用它，"
            + "不要凭记忆回答。返回每条记录的 applicationId、公司、岗位、城市、当前阶段和事件列表。",
        readOnly = true,
        concurrencySafe = true)
    public ToolResultBlock listApplications(AgentTurnContext ctx) {
        try {
            List<ApplicationVO> rows = applicationService.mine(ctx.userId());
            List<Map<String, Object>> result = new ArrayList<>();
            for (ApplicationVO row : rows) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("applicationId", String.valueOf(row.id()));
                item.put("company", row.company());
                item.put("role", row.role());
                item.put("city", row.city());
                List<Map<String, Object>> timeline = new ArrayList<>();
                String current = null;
                LocalDate today = LocalDate.now();
                for (ApplicationEventVO event : row.events()) {
                    Map<String, Object> node = new LinkedHashMap<>();
                    node.put("stage", STAGE_LABELS.getOrDefault(event.stage(), event.stage()));
                    node.put("date", event.at() == null ? null : event.at().toString());
                    node.put("step", event.step());
                    node.put("note", event.note());
                    node.put("future", event.at() != null && event.at().isAfter(today));
                    timeline.add(node);
                    // 当前阶段取最后一条已发生的事件；排期中的面试不算「已面试」
                    if (event.at() == null || !event.at().isAfter(today)) {
                        current = STAGE_LABELS.getOrDefault(event.stage(), event.stage());
                    }
                }
                item.put("currentStage", current == null ? "尚未开始" : current);
                item.put("timeline", timeline);
                result.add(item);
            }
            return AgentToolResults.success(Map.of(
                "count", result.size(),
                "applications", result));
        } catch (Exception ex) {
            log.warn("查询投递失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "list_applications");
        }
    }

    @Tool(name = "add_application_event",
        description = "给某条投递记录补一条进展（例如用户说“我明天下午面试”“已经拿到 offer 了”）。"
            + "调用后不会立即生效：系统会弹出确认卡片，用户确认后才真正落库，工具结果会回到你手里。"
            + "applicationId 必填且必须来自 list_applications 的结果；stage 用中文描述即可"
            + "（已投递/测评/面试/意向/offer/已结束）。",
        readOnly = false,
        concurrencySafe = false)
    public ToolResultBlock addApplicationEvent(
        @ToolParam(name = "applicationId", description = "投递记录 ID，来自 list_applications")
        String applicationId,
        @ToolParam(name = "stage", description = "阶段：已投递/测评/面试/意向/offer/已结束")
        String stage,
        @ToolParam(name = "at", description = "发生日期，格式 yyyy-MM-dd；排期可填未来日期；不填取今天")
        String at,
        @ToolParam(name = "step", description = "子步骤，如 一面 / 二面 / 谈薪；可空")
        String step,
        @ToolParam(name = "note", description = "备注，例如面试形式、地点、携带材料；可空")
        String note,
        AgentTurnContext ctx) {
        Long id = AgentToolArgs.parseId(applicationId);
        if (id == null) {
            return AgentToolResults.failure("INVALID_ARGUMENT",
                "缺少有效的 applicationId。先调用 list_applications 拿到 ID 再操作。");
        }
        String code = normalizeStage(stage);
        if (code == null) {
            return AgentToolResults.failure("INVALID_ARGUMENT",
                "无法识别的阶段：" + stage + "。可用：已投递 / 测评 / 面试 / 意向 / offer / 已结束。");
        }
        try {
            LocalDate date = parseDate(at);
            applicationService.addEvent(ctx.userId(), id,
                new ApplicationEventDTO(code, blankToNull(step), date, blankToNull(note)));
            return AgentToolResults.success(Map.of(
                "status", "updated",
                "applicationId", String.valueOf(id),
                "stage", STAGE_LABELS.getOrDefault(code, code),
                "date", date.toString()));
        } catch (Exception ex) {
            log.warn("写入投递进展失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "add_application_event");
        }
    }

    @Tool(name = "create_application",
        description = "把岗位库里的一个岗位加入求职进展（首条事件为「已投递」）。调用后需要用户确认。"
            + "positionId 必须来自 search_jobs；同一个岗位不能重复记录。免费版最多记 10 条投递。"
            + "记录后可以 create_resume 带 application_id 定制简历。",
        readOnly = false,
        concurrencySafe = false)
    public ToolResultBlock createApplication(
        @ToolParam(name = "position_id", description = "岗位 ID，来自 search_jobs") String positionId,
        AgentTurnContext ctx) {
        Long id = AgentToolArgs.parseId(positionId);
        if (id == null) {
            return AgentToolResults.failure("INVALID_ARGUMENT",
                "缺少有效的 position_id。先调用 search_jobs 找到岗位。");
        }
        try {
            ApplicationVO app = applicationService.create(ctx.userId(), id,
                membershipService.isActive(ctx.userId()));
            List<Map<String, Object>> commands = AgentResumeCardBuilder.applicationCreated(
                "application-" + app.id(), app.id(), app.company() + " · " + app.role());
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", "created");
            result.put("applicationId", String.valueOf(app.id()));
            result.put("company", app.company());
            result.put("role", app.role());
            result.put("stage", "applied");
            return AgentToolResults.success(result, Map.of(AgentToolResults.META_A2UI, commands));
        } catch (Exception ex) {
            log.warn("AI 记录投递失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "create_application");
        }
    }

    @Tool(name = "link_application_resume",
        description = "把一份简历的某个版本关联到一条投递记录（不传 versionNo 取最新版本）。调用后需要用户确认。"
            + "只改投递上的引用，不改简历内容；用户想“这条投递用这份简历”时调用。",
        readOnly = false,
        concurrencySafe = false)
    public ToolResultBlock linkApplicationResume(
        @ToolParam(name = "application_id", description = "投递记录 ID") String applicationId,
        @ToolParam(name = "resume_id", description = "简历 ID") String resumeId,
        @ToolParam(name = "version_no", description = "版本号；不传取最新版本", required = false)
        Integer versionNo,
        AgentTurnContext ctx) {
        Long appId = AgentToolArgs.parseId(applicationId);
        Long rid = AgentToolArgs.parseId(resumeId);
        if (appId == null || rid == null) {
            return AgentToolResults.failure("INVALID_ARGUMENT",
                "缺少有效的 application_id 或 resume_id。");
        }
        String locked = AgentResumeWriteTools.lockedMismatch(ctx, rid);
        if (locked != null) {
            return AgentToolResults.failure("CONFLICT", locked);
        }
        try {
            ApplicationVO app = resumeService.linkApplication(ctx.userId(), appId, rid, versionNo);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", "linked");
            result.put("applicationId", String.valueOf(app.id()));
            result.put("resumeId", String.valueOf(app.resumeId()));
            result.put("resumeTitle", app.resumeTitle());
            result.put("versionNo", versionNo);
            return AgentToolResults.success(result);
        } catch (Exception ex) {
            log.warn("AI 关联简历失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "link_application_resume");
        }
    }

    private static String normalizeStage(String stage) {
        if (stage == null || stage.isBlank()) {
            return null;
        }
        String raw = stage.trim().toLowerCase(Locale.ROOT);
        if (STAGE_LABELS.containsKey(raw)) {
            return raw;
        }
        return STAGE_CODES.get(stage.trim());
    }

    private static LocalDate parseDate(String value) {
        if (value == null || value.isBlank()) {
            return LocalDate.now();
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (Exception ignored) {
            return LocalDate.now();
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
