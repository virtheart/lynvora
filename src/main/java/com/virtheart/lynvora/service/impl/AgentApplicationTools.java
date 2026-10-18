package com.virtheart.lynvora.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.virtheart.lynvora.entity.VhAgentAction;
import com.virtheart.lynvora.entity.vo.ApplicationEventVO;
import com.virtheart.lynvora.entity.vo.ApplicationVO;
import com.virtheart.lynvora.service.AgentActionService;
import com.virtheart.lynvora.service.ApplicationService;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 会话可调用的投递记录工具。
 *
 * <p>查询直接读；写进展只能「提议」：先落 vh_agent_action（pending），推一张确认卡片，
 * 用户点「确认写入」才由 AgentActionService 真正写事件表。模型没有直接改数据的路径。
 */
@Slf4j
@RequiredArgsConstructor
public class AgentApplicationTools {

    private static final ObjectMapper objectMapper = new ObjectMapper();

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

    private final AgentActionService actionService;

    private final Long userId;

    private final Consumer<List<Map<String, Object>>> cardSink;

    @Tool(name = "list_applications",
        description = "查询当前用户全部的投递记录与进展时间线。用户问“我投了哪些岗位/进展如何/那个投递怎么样了”时先调用它，"
            + "不要凭记忆回答。返回每条记录的 applicationId、公司、岗位、城市、当前阶段和事件列表。",
        readOnly = true,
        concurrencySafe = true)
    public String listApplications() {
        try {
            List<ApplicationVO> rows = applicationService.mine(userId);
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
            return objectMapper.writeValueAsString(Map.of(
                "count", result.size(),
                "applications", result));
        } catch (Exception ex) {
            log.warn("查询投递失败：{}", ex.getMessage());
            return "查询投递记录失败：" + ex.getMessage();
        }
    }

    @Tool(name = "propose_application_event",
        description = "提议给某条投递记录补一条进展（例如用户说“我明天下午面试”“已经拿到 offer 了”）。"
            + "不会立即生效：会生成确认卡片，用户点「确认写入」后才落库。"
            + "applicationId 必填且必须来自 list_applications 的结果；stage 用中文描述即可"
            + "（已投递/测评/面试/意向/offer/已结束）。",
        readOnly = false,
        concurrencySafe = false)
    public String proposeApplicationEvent(
        @ToolParam(name = "applicationId", description = "投递记录 ID，来自 list_applications")
        String applicationId,
        @ToolParam(name = "stage", description = "阶段：已投递/测评/面试/意向/offer/已结束")
        String stage,
        @ToolParam(name = "at", description = "发生日期，格式 yyyy-MM-dd；排期可填未来日期；不填取今天")
        String at,
        @ToolParam(name = "step", description = "子步骤，如 一面 / 二面 / 谈薪；可空")
        String step,
        @ToolParam(name = "note", description = "备注，例如面试形式、地点、携带材料；可空")
        String note) {
        try {
            Long id = parseId(applicationId);
            if (id == null) {
                return "缺少有效的 applicationId。先调用 list_applications 拿到 ID 再提议。";
            }
            String code = normalizeStage(stage);
            if (code == null) {
                return "无法识别的阶段：" + stage + "。可用：已投递 / 测评 / 面试 / 意向 / offer / 已结束。";
            }
            LocalDate date = parseDate(at);
            String target = describe(id);

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("applicationId", String.valueOf(id));
            payload.put("stage", code);
            payload.put("at", date.toString());
            payload.put("step", blankToNull(step));
            payload.put("note", blankToNull(note));

            String summary = target + "：新增 " + STAGE_LABELS.getOrDefault(code, code)
                + (step == null || step.isBlank() ? "" : "（" + step.trim() + "）")
                + " · " + date;

            VhAgentAction action = actionService.propose(userId, "application_event", null,
                objectMapper.writeValueAsString(payload), summary);
            cardSink.accept(ProfileCardBuilder.confirmAction(
                "action-" + action.getId(), String.valueOf(action.getId()), "投递进展",
                action.getSummary() == null ? summary : action.getSummary()));
            return "已生成待确认的进展（actionId=" + action.getId()
                + "），已展示确认卡片，用户点「确认写入」后才会落库。不要声称已经记好了。";
        } catch (Exception ex) {
            log.warn("提议投递进展失败：{}", ex.getMessage());
            return "生成待确认进展失败：" + ex.getMessage() + "。确认 applicationId 是否属于当前用户。";
        }
    }

    /** 用公司 + 岗位做摘要，比一串 id 好核对 */
    private String describe(Long applicationId) {
        return applicationService.mine(userId).stream()
            .filter(row -> row.id().equals(applicationId))
            .findFirst()
            .map(row -> row.company() + " · " + row.role())
            .orElse("投递 #" + applicationId);
    }

    private static Long parseId(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ignored) {
            return null;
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
