package com.virtheart.lynvora.service.impl;

import com.virtheart.lynvora.entity.dto.ResumeCreateDTO;
import com.virtheart.lynvora.entity.vo.ResumeVO;
import com.virtheart.lynvora.service.ResumeQuotaService;
import com.virtheart.lynvora.service.ResumeService;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 会话可调用的简历写入工具：新建、改写、换模板、存版本、回滚、导入、复制、删除。
 *
 * <p>这一组是会员能力，服务端本来就要求会员才能 AI 写入。工具集按会员身份决定这一组
 * 是否激活：非会员账号的模型看不到这些工具，因此不会出现「先弹确认卡、确认后才告诉用户
 * 做不了」的流程。
 *
 * <p>写入全部走权限层 ASK：模型调用后整个回合暂停、弹确认卡片，用户确认后才执行。
 * 额度、所有权、可编辑状态和联系方式保护都在 {@link ResumeService} 与
 * {@link ResumeQuotaService} 里收口，工具只负责把模型参数转成服务调用。
 *
 * <p>工具是无状态单例，当前用户由 {@link AgentTurnContext} 注入。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentResumeWriteTools {

    private final ResumeService resumeService;

    private final ResumeQuotaService quotaService;

    private final AgentToolErrors errors;

    @Tool(name = "create_resume",
        description = "新建一份简历。调用后不会立即生效：系统会弹确认卡片，用户确认后才创建。"
            + "templateId 必填，且必须是用户刚刚在模板卡上选定的那一套（来自 show_resume_templates 或 "
            + "list_resume_templates）；用户没选之前不要调用本工具。"
            + "fill_from_profile=true 时先把个人信息写进简历"
            + "（推荐，联系方式由服务端从个人信息带入）。可带 position_id/application_id 记录目标岗位；"
            + "带 application_id 时新简历的最新版本会自动关联到这条投递。"
            + "创建后可以用 update_resume_data 或 update_resume_section 继续写入正文。",
        readOnly = false,
        concurrencySafe = false)
    public ToolResultBlock createResume(
        @ToolParam(name = "template_id", description = "模板 ID，来自用户选定的模板")
        String templateId,
        @ToolParam(name = "title", description = "简历标题；可空，默认「我的简历」", required = false)
        String title,
        @ToolParam(name = "fill_from_profile",
            description = "是否从个人信息填充基本信息与经历；默认 false", required = false)
        Boolean fillFromProfile,
        @ToolParam(name = "base_resume_id", description = "以此简历为底复制；可空", required = false)
        String baseResumeId,
        @ToolParam(name = "position_id", description = "目标岗位 ID；可空", required = false)
        String positionId,
        @ToolParam(name = "application_id", description = "关联的投递记录 ID；可空", required = false)
        String applicationId,
        AgentTurnContext ctx) {
        if (ctx.lockedResumeId() != null) {
            return AgentToolResults.failure("CONFLICT", lockedCreationHint(ctx));
        }
        Long tid = AgentToolArgs.parseId(templateId);
        if (tid == null) {
            return AgentToolResults.failure("INVALID_ARGUMENT",
                "缺少有效的 template_id。先用 show_resume_templates 让用户选一套模板。");
        }
        try {
            quotaService.assertCanUseAiWrite(ctx.userId());
            ResumeVO resume = resumeService.create(ctx.userId(), new ResumeCreateDTO(
                title, tid, AgentToolArgs.parseId(baseResumeId), Boolean.TRUE.equals(fillFromProfile),
                AgentToolArgs.parseId(positionId), AgentToolArgs.parseId(applicationId)));
            List<Map<String, Object>> commands = AgentResumeCardBuilder.resume(
                "resume-created-" + resume.id(), "简历已创建", resume,
                "可以继续补内容，或打开编辑器调整章节顺序与展示。");
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", "created");
            result.put("resumeId", String.valueOf(resume.id()));
            result.put("title", resume.title());
            result.put("templateName", resume.templateName());
            result.put("target", resume.targetPositionLabel());
            result.put("versionCount", resume.versionCount());
            return AgentToolResults.success(result, Map.of(AgentToolResults.META_A2UI, commands));
        } catch (Exception ex) {
            log.warn("AI 新建简历失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "create_resume");
        }
    }

    @Tool(name = "update_resume_section",
        description = "按章节改写简历内容，适合局部修改（改简介、换一段经历、调整技能）。调用后需要用户在确认卡片确认。"
            + "section 取值：basic（对象，可含 name/city/jobStatus/graduationYear）、intent（对象，可含 targetRole/"
            + "targetCity/expectedSalary）、summary（字符串）、educations/experiences/projects/skills/awards/"
            + "certificates（数组）。payload 必须是 JSON 字符串，数组元素字段见 update_resume_data 的说明。"
            + "summary 用一句话说明改了什么。手机号、邮箱、照片不在这条工具的写入范围。",
        readOnly = false,
        concurrencySafe = false)
    public ToolResultBlock updateResumeSection(
        @ToolParam(name = "resume_id", description = "简历 ID，来自 list_resumes") String resumeId,
        @ToolParam(name = "section", description = "basic / intent / summary / educations / experiences / "
            + "projects / skills / awards / certificates") String section,
        @ToolParam(name = "payload", description = "该章节的新内容，JSON 字符串") String payload,
        @ToolParam(name = "summary", description = "一句话说明改了什么，给用户核对") String summary,
        AgentTurnContext ctx) {
        Long id = AgentToolArgs.parseId(resumeId);
        if (id == null) {
            return AgentToolResults.failure("INVALID_ARGUMENT",
                "缺少有效的 resume_id。先调用 list_resumes 拿到 ID。");
        }
        String locked = lockedMismatch(ctx, id);
        if (locked != null) {
            return AgentToolResults.failure("CONFLICT", locked);
        }
        try {
            ResumeVO resume = resumeService.aiUpdateSection(ctx.userId(), id, section, payload, summary,
                ctx.conversationId());
            List<Map<String, Object>> commands = AgentResumeCardBuilder.resume(
                AgentA2ui.surfaceId("resume-updated"), "简历已更新", resume,
                summary == null || summary.isBlank() ? "已生成新版本，可随时回退。" : summary);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", "updated");
            result.put("resumeId", String.valueOf(resume.id()));
            result.put("section", section);
            result.put("versionCount", resume.versionCount());
            return AgentToolResults.success(result, Map.of(AgentToolResults.META_A2UI, commands));
        } catch (Exception ex) {
            log.warn("AI 更新简历章节失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "update_resume_section");
        }
    }

    @Tool(name = "update_resume_data",
        description = "用一份完整的 ResumeData JSON 替换简历正文（适合按岗位整体重写）。调用后需要用户确认。"
            + "data 必须是 JSON 字符串，结构：{schemaVersion:1, name, city, jobStatus, graduationYear, "
            + "targetRole, targetCity, expectedSalary, summary, educations:[{school,major,degree,start,end,gpa,"
            + "detail}], experiences:[{company,role,type,city,start,end,highlights:[字符串]}], projects:[{name,"
            + "role,start,end,highlights:[字符串]}], skills:[{name,level}]（level：了解/熟悉/熟练/精通）, "
            + "awards:[{name,date,detail}], certificates:[{name,date,detail}]}。"
            + "字符串缺失留空串；数量上限：教育 6、经历 12、项目 8、技能 30、奖项/证书各 10；summary 不超过 1000 字。"
            + "phone/email/photo 一律不要传，服务端会保留原值。先 get_resume 拿现状，再生成完整 data。"
            + "summary 用一句话说明这次改写。",
        readOnly = false,
        concurrencySafe = false)
    public ToolResultBlock updateResumeData(
        @ToolParam(name = "resume_id", description = "简历 ID，来自 list_resumes") String resumeId,
        @ToolParam(name = "data", description = "完整 ResumeData，JSON 字符串") String data,
        @ToolParam(name = "summary", description = "一句话说明改写内容，给用户核对") String summary,
        AgentTurnContext ctx) {
        Long id = AgentToolArgs.parseId(resumeId);
        if (id == null) {
            return AgentToolResults.failure("INVALID_ARGUMENT",
                "缺少有效的 resume_id。先调用 list_resumes 拿到 ID。");
        }
        String locked = lockedMismatch(ctx, id);
        if (locked != null) {
            return AgentToolResults.failure("CONFLICT", locked);
        }
        try {
            ResumeVO resume = resumeService.aiReplaceData(ctx.userId(), id, data, summary, ctx.conversationId());
            List<Map<String, Object>> commands = AgentResumeCardBuilder.resume(
                AgentA2ui.surfaceId("resume-updated"), "简历已更新", resume,
                summary == null || summary.isBlank() ? "已按新内容生成版本，可随时回退。" : summary);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", "updated");
            result.put("resumeId", String.valueOf(resume.id()));
            result.put("versionCount", resume.versionCount());
            return AgentToolResults.success(result, Map.of(AgentToolResults.META_A2UI, commands));
        } catch (Exception ex) {
            log.warn("AI 重写简历失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "update_resume_data");
        }
    }

    @Tool(name = "set_resume_template",
        description = "给已有简历更换模板。调用后需要用户确认。模板会替换版式与展示配置，已写的内容不会丢；"
            + "会在版本历史里留一条记录。templateId 来自 list_resume_templates，且必须可用（会员模板需会员）。",
        readOnly = false,
        concurrencySafe = false)
    public ToolResultBlock setResumeTemplate(
        @ToolParam(name = "resume_id", description = "简历 ID") String resumeId,
        @ToolParam(name = "template_id", description = "目标模板 ID") String templateId,
        AgentTurnContext ctx) {
        Long id = AgentToolArgs.parseId(resumeId);
        Long tid = AgentToolArgs.parseId(templateId);
        if (id == null || tid == null) {
            return AgentToolResults.failure("INVALID_ARGUMENT", "缺少有效的 resume_id 或 template_id。");
        }
        String locked = lockedMismatch(ctx, id);
        if (locked != null) {
            return AgentToolResults.failure("CONFLICT", locked);
        }
        try {
            ResumeVO resume = resumeService.aiSetTemplate(ctx.userId(), id, tid, ctx.conversationId());
            List<Map<String, Object>> commands = AgentResumeCardBuilder.resume(
                AgentA2ui.surfaceId("resume-template"), "模板已更换", resume,
                "已生成新版本；内容没有变化，只换了版式。");
            return AgentToolResults.success(Map.of(
                "status", "updated",
                "resumeId", String.valueOf(resume.id()),
                "templateName", resume.templateName()), Map.of(AgentToolResults.META_A2UI, commands));
        } catch (Exception ex) {
            log.warn("AI 更换模板失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "set_resume_template");
        }
    }

    @Tool(name = "save_resume_version",
        description = "把当前草稿保存为一个新版本。调用后需要用户确认。AI 的正文写入本身已经自动生成版本，"
            + "只有用户手动改过草稿、需要固化当前内容时才调用。",
        readOnly = false,
        concurrencySafe = false)
    public ToolResultBlock saveResumeVersion(
        @ToolParam(name = "resume_id", description = "简历 ID") String resumeId,
        @ToolParam(name = "summary", description = "版本说明，可空", required = false) String summary,
        AgentTurnContext ctx) {
        Long id = AgentToolArgs.parseId(resumeId);
        if (id == null) {
            return AgentToolResults.failure("INVALID_ARGUMENT", "缺少有效的 resume_id。");
        }
        String locked = lockedMismatch(ctx, id);
        if (locked != null) {
            return AgentToolResults.failure("CONFLICT", locked);
        }
        try {
            ResumeVO resume = resumeService.aiSaveVersion(ctx.userId(), id, summary, ctx.conversationId());
            return AgentToolResults.success(Map.of(
                "status", "saved",
                "resumeId", String.valueOf(resume.id()),
                "versionCount", resume.versionCount()));
        } catch (Exception ex) {
            log.warn("保存简历版本失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "save_resume_version");
        }
    }

    @Tool(name = "rollback_resume",
        description = "把简历回退到指定历史版本。调用后需要用户确认。回退会生成一条新的回退版本，"
            + "原版本仍然保留。versionNo 先用 list_resume_versions 查。",
        readOnly = false,
        concurrencySafe = false)
    public ToolResultBlock rollbackResume(
        @ToolParam(name = "resume_id", description = "简历 ID") String resumeId,
        @ToolParam(name = "version_no", description = "要回退到的版本号") Integer versionNo,
        AgentTurnContext ctx) {
        Long id = AgentToolArgs.parseId(resumeId);
        if (id == null || versionNo == null || versionNo < 1) {
            return AgentToolResults.failure("INVALID_ARGUMENT",
                "缺少有效的 resume_id 或 version_no。先调用 list_resume_versions。");
        }
        String locked = lockedMismatch(ctx, id);
        if (locked != null) {
            return AgentToolResults.failure("CONFLICT", locked);
        }
        try {
            ResumeVO resume = resumeService.aiRollback(ctx.userId(), id, versionNo, ctx.conversationId());
            List<Map<String, Object>> commands = AgentResumeCardBuilder.resume(
                AgentA2ui.surfaceId("resume-rollback"), "已回退到 v" + versionNo, resume,
                "回退也生成了一条新版本，原来的历史版本仍在。");
            return AgentToolResults.success(Map.of(
                "status", "rolled_back",
                "resumeId", String.valueOf(resume.id()),
                "versionNo", versionNo,
                "versionCount", resume.versionCount()), Map.of(AgentToolResults.META_A2UI, commands));
        } catch (Exception ex) {
            log.warn("回退简历失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "rollback_resume");
        }
    }

    @Tool(name = "import_resume_profile",
        description = "把个人信息导入简历的指定章节（替换选中章节，不是合并），并生成一个版本。调用后需要用户确认。"
            + "sections 用逗号分隔，可选：intent, summary, educations, experiences, projects, skills, awards, "
            + "certificates；传 all 表示全部。只导入个人信息里已有的内容。",
        readOnly = false,
        concurrencySafe = false)
    public ToolResultBlock importResumeProfile(
        @ToolParam(name = "resume_id", description = "简历 ID") String resumeId,
        @ToolParam(name = "sections",
            description = "intent, summary, educations, experiences, projects, skills, awards, certificates 或 all")
        String sections,
        AgentTurnContext ctx) {
        Long id = AgentToolArgs.parseId(resumeId);
        if (id == null) {
            return AgentToolResults.failure("INVALID_ARGUMENT", "缺少有效的 resume_id。");
        }
        String locked = lockedMismatch(ctx, id);
        if (locked != null) {
            return AgentToolResults.failure("CONFLICT", locked);
        }
        List<String> keys = parseSections(sections);
        if (keys.isEmpty()) {
            return AgentToolResults.failure("INVALID_ARGUMENT",
                "没有可导入的章节。可用：intent / summary / educations / experiences / projects / "
                    + "skills / awards / certificates / all。");
        }
        try {
            ResumeVO resume = resumeService.aiImportProfile(ctx.userId(), id, keys, ctx.conversationId());
            List<Map<String, Object>> commands = AgentResumeCardBuilder.resume(
                AgentA2ui.surfaceId("resume-import"), "个人信息已导入", resume,
                "导入只替换选中章节，已生成可回退的版本。");
            return AgentToolResults.success(Map.of(
                "status", "imported",
                "resumeId", String.valueOf(resume.id()),
                "sections", keys,
                "versionCount", resume.versionCount()), Map.of(AgentToolResults.META_A2UI, commands));
        } catch (Exception ex) {
            log.warn("AI 导入个人信息失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "import_resume_profile");
        }
    }

    @Tool(name = "duplicate_resume",
        description = "复制一份简历（连同内容与模板），用于按不同岗位维护多个版本。调用后需要用户确认。"
            + "会占用一个简历名额。",
        readOnly = false,
        concurrencySafe = false)
    public ToolResultBlock duplicateResume(
        @ToolParam(name = "resume_id", description = "要复制的简历 ID") String resumeId,
        @ToolParam(name = "title", description = "新简历标题，可空", required = false) String title,
        AgentTurnContext ctx) {
        Long id = AgentToolArgs.parseId(resumeId);
        if (id == null) {
            return AgentToolResults.failure("INVALID_ARGUMENT", "缺少有效的 resume_id。");
        }
        if (ctx.lockedResumeId() != null) {
            return AgentToolResults.failure("CONFLICT", lockedCreationHint(ctx));
        }
        try {
            ResumeVO resume = resumeService.aiDuplicate(ctx.userId(), id, title);
            List<Map<String, Object>> commands = AgentResumeCardBuilder.resume(
                "resume-copy-" + resume.id(), "已复制简历", resume, "可以继续按新岗位调整内容。");
            return AgentToolResults.success(Map.of(
                "status", "created",
                "resumeId", String.valueOf(resume.id()),
                "title", resume.title()), Map.of(AgentToolResults.META_A2UI, commands));
        } catch (Exception ex) {
            log.warn("AI 复制简历失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "duplicate_resume");
        }
    }

    @Tool(name = "delete_resume",
        description = "删除一份简历及其全部版本。调用后需要用户确认，确认后不可恢复。"
            + "已关联的投递记录会保留简历标题快照。用户明确要求删除时才调用，不要主动建议删除。",
        readOnly = false,
        concurrencySafe = false)
    public ToolResultBlock deleteResume(
        @ToolParam(name = "resume_id", description = "要删除的简历 ID") String resumeId,
        AgentTurnContext ctx) {
        Long id = AgentToolArgs.parseId(resumeId);
        if (id == null) {
            return AgentToolResults.failure("INVALID_ARGUMENT", "缺少有效的 resume_id。");
        }
        String locked = lockedMismatch(ctx, id);
        if (locked != null) {
            return AgentToolResults.failure("CONFLICT", locked);
        }
        if (ctx.lockedResumeId() != null) {
            return AgentToolResults.failure("CONFLICT",
                "当前投递关联的简历不能在这里删除；如需删除或更换，请到「我的简历」操作。");
        }
        try {
            resumeService.aiRemove(ctx.userId(), id);
            return AgentToolResults.success(Map.of(
                "status", "deleted",
                "resumeId", String.valueOf(id)));
        } catch (Exception ex) {
            log.warn("AI 删除简历失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "delete_resume");
        }
    }

    // ------------------------------------------------------------------ 工具函数

    /** 投递页面锁定了简历时，拒绝改写其他简历，并把模型引回正确的那一份 */
    static String lockedMismatch(AgentTurnContext ctx, Long resumeId) {
        if (ctx.lockedResumeId() == null || ctx.lockedResumeId().equals(resumeId)) {
            return null;
        }
        return "这条投递只关联 resumeId=" + ctx.lockedResumeId() + " 的简历，本轮只能修改这一份；"
            + "请把 resume_id 改为 " + ctx.lockedResumeId() + " 后重试，不要新建、复制或关联其他简历。";
    }

    static String lockedCreationHint(AgentTurnContext ctx) {
        return "这条投递已关联 resumeId=" + ctx.lockedResumeId() + " 的简历，一个岗位只能对应一份简历；"
            + "不要新建或复制，请用 get_resume 读取这份简历，再用 update_resume_section / "
            + "update_resume_data 修改。";
    }

    private static final List<String> IMPORTABLE_SECTIONS = List.of(
        "intent", "summary", "educations", "experiences", "projects", "skills", "awards",
        "certificates");

    private static List<String> parseSections(String value) {
        if (value == null || value.isBlank() || "all".equalsIgnoreCase(value.trim())) {
            return IMPORTABLE_SECTIONS;
        }
        List<String> keys = new ArrayList<>();
        for (String part : value.trim().toLowerCase(Locale.ROOT).split("[\\s,，、]+")) {
            if (part.isBlank()) {
                continue;
            }
            if ("all".equals(part)) {
                return IMPORTABLE_SECTIONS;
            }
            if (IMPORTABLE_SECTIONS.contains(part) && !keys.contains(part)) {
                keys.add(part);
            }
        }
        return keys;
    }
}
