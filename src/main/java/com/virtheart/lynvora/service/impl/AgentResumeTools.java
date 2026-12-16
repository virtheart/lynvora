package com.virtheart.lynvora.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.entity.vo.ResumeListItemVO;
import com.virtheart.lynvora.entity.vo.ResumeListVO;
import com.virtheart.lynvora.entity.vo.ResumeTemplateVO;
import com.virtheart.lynvora.entity.vo.ResumeVO;
import com.virtheart.lynvora.entity.vo.ResumeVersionItemVO;
import com.virtheart.lynvora.service.MembershipService;
import com.virtheart.lynvora.service.ResumeService;
import com.virtheart.lynvora.service.ResumeTemplateService;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 会话可调用的简历读取与展示工具。
 *
 * <p>读工具放行，写工具在 {@link AgentResumeWriteTools} 里、走权限层 ASK。
 *
 * <p>查数据的工具只回数据，出卡片的工具单独一组（show_*）：卡片是结论，
 * 该不该给、给哪几条由模型决定，工具不替它选。
 *
 * <p>简历正文工具不返回手机号、邮箱与照片：模型不需要这些字段来改写内容，
 * 服务端也会在写入时保留原值。
 *
 * <p>工具是无状态单例，当前用户由 {@link AgentTurnContext} 注入。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentResumeTools {

    private final ResumeService resumeService;

    private final ResumeTemplateService templateService;

    private final MembershipService membershipService;

    private final AgentToolErrors errors;

    // ------------------------------------------------------------------ 读

    @Tool(name = "list_resumes",
        description = "查询当前用户的全部简历与额度（会员可存 20 份，每份版本数会员不限、免费版 3 个）。"
            + "用户问“我有哪些简历/哪份简历怎么样了”时先调用，不要凭记忆回答。"
            + "返回 quota 与 resumes（resumeId、标题、模板、目标岗位、版本数、是否可编辑）。"
            + "本工具只返回数据；要给用户看简历卡片时再调 show_resumes。",
        readOnly = true,
        concurrencySafe = true)
    public ToolResultBlock listResumes(AgentTurnContext ctx) {
        try {
            ResumeListVO list = resumeService.list(ctx.userId());
            List<Map<String, Object>> rows = new ArrayList<>();
            for (ResumeListItemVO item : list.resumes()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("resumeId", String.valueOf(item.id()));
                row.put("title", item.title());
                row.put("templateName", item.templateName());
                row.put("target", item.targetPositionLabel());
                row.put("versionCount", item.versionCount());
                row.put("draftDirty", item.draftDirty());
                row.put("editable", item.editable());
                row.put("updatedAt", item.updateTime() == null
                    ? null : item.updateTime().toInstant().toString());
                rows.add(row);
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("quota", list.quota());
            result.put("resumes", rows);
            return AgentToolResults.success(result);
        } catch (Exception ex) {
            log.warn("查询简历失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "list_resumes");
        }
    }

    @Tool(name = "show_resumes",
        description = "把当前用户的简历列表做成卡片给用户看。list_resumes 只回数据、不出卡；"
            + "用户想看到自己的简历长什么样时才调它。调用后本回合就结束，"
            + "所以先在正文里说清你要指出什么，再调它。",
        readOnly = true,
        concurrencySafe = true,
        returnDirect = true)
    public ToolResultBlock showResumes(AgentTurnContext ctx) {
        try {
            ResumeListVO list = resumeService.list(ctx.userId());
            if (list.resumes().isEmpty()) {
                return AgentToolResults.presented("你还没有简历，可以让我按模板新建一份。", null);
            }
            List<Map<String, Object>> commands = AgentResumeCardBuilder.resumeList(list.resumes(),
                AgentA2ui.surfaceId("resume-list"));
            return AgentToolResults.presented("已列出你的 " + list.resumes().size() + " 份简历。", commands);
        } catch (Exception ex) {
            log.warn("展示简历列表失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "show_resumes");
        }
    }

    @Tool(name = "get_resume",
        description = "读取一份简历的完整结构化内容与版本概况。做改写、按岗位定制、检查缺什么之前必须调用。"
            + "入参 resumeId 来自 list_resumes；返回 data 字段可直接按 ResumeData 修改。"
            + "为保护隐私，返回内容不含手机号、邮箱与照片，写入时后端也会保留原值。",
        readOnly = true,
        concurrencySafe = true)
    public ToolResultBlock getResume(
        @ToolParam(name = "resume_id", description = "简历 ID，来自 list_resumes") String resumeId,
        AgentTurnContext ctx) {
        Long id = AgentToolArgs.parseId(resumeId);
        if (id == null) {
            return AgentToolResults.failure("INVALID_ARGUMENT",
                "缺少有效的 resume_id。先调用 list_resumes 拿到 ID。");
        }
        try {
            ResumeVO resume = resumeService.detail(ctx.userId(), id);
            Map<String, Object> data = AgentToolResults.OBJECT_MAPPER.convertValue(resume.data(),
                new TypeReference<Map<String, Object>>() {
                });
            Object photo = data.remove("photo");
            data.remove("phone");
            data.remove("email");

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("resumeId", String.valueOf(resume.id()));
            result.put("title", resume.title());
            result.put("templateId", String.valueOf(resume.templateId()));
            result.put("templateName", resume.templateName());
            result.put("target", resume.targetPositionLabel());
            result.put("revision", resume.revision());
            result.put("versionCount", resume.versionCount());
            result.put("draftDirty", resume.draftDirty());
            result.put("editable", resume.editable());
            result.put("hasPhoto", photo != null && !String.valueOf(photo).isBlank());
            result.put("data", data);
            return AgentToolResults.success(result);
        } catch (Exception ex) {
            log.warn("读取简历失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "get_resume");
        }
    }

    @Tool(name = "show_resume",
        description = "把一份简历做成卡片给用户看（标题、模板、版本数与打开入口）。"
            + "get_resume 只回数据、不出卡；用户想看某一份简历的概览时才调它。"
            + "调用后本回合就结束，先在正文里说清要点再调它。",
        readOnly = true,
        concurrencySafe = true,
        returnDirect = true)
    public ToolResultBlock showResume(
        @ToolParam(name = "resume_id", description = "简历 ID，来自 list_resumes") String resumeId,
        AgentTurnContext ctx) {
        Long id = AgentToolArgs.parseId(resumeId);
        if (id == null) {
            return AgentToolResults.failure("INVALID_ARGUMENT",
                "缺少有效的 resume_id。先调用 list_resumes 拿到 ID。");
        }
        try {
            ResumeVO resume = resumeService.detail(ctx.userId(), id);
            List<Map<String, Object>> commands = AgentResumeCardBuilder.resume(
                "resume-show-" + resume.id(), resume.title(), resume,
                "打开可以逐段调整，也可以直接让我继续改。");
            return AgentToolResults.presented("已展示《" + resume.title() + "》。", commands);
        } catch (Exception ex) {
            log.warn("展示简历失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "show_resume");
        }
    }

    @Tool(name = "list_resume_versions",
        description = "列出某份简历的历史版本（版本号、类型、摘要、是否最新）。用户要回退或比较修改时先调用它，"
            + "再决定 rollback_resume 的目标版本号。",
        readOnly = true,
        concurrencySafe = true)
    public ToolResultBlock listResumeVersions(
        @ToolParam(name = "resume_id", description = "简历 ID，来自 list_resumes") String resumeId,
        AgentTurnContext ctx) {
        Long id = AgentToolArgs.parseId(resumeId);
        if (id == null) {
            return AgentToolResults.failure("INVALID_ARGUMENT",
                "缺少有效的 resume_id。先调用 list_resumes 拿到 ID。");
        }
        try {
            PageResult<ResumeVersionItemVO> page = resumeService.versions(ctx.userId(), id, 1, 50);
            List<Map<String, Object>> rows = new ArrayList<>();
            for (ResumeVersionItemVO item : page.records()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("versionNo", item.versionNo());
                row.put("changeType", item.changeType());
                row.put("changeSummary", item.changeSummary());
                row.put("sourceVersionNo", item.sourceVersionNo());
                row.put("latest", item.latest());
                row.put("createdAt", item.createTime() == null
                    ? null : item.createTime().toInstant().toString());
                rows.add(row);
            }
            return AgentToolResults.success(Map.of(
                "resumeId", String.valueOf(id),
                "versions", rows));
        } catch (Exception ex) {
            log.warn("读取简历版本失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "list_resume_versions");
        }
    }

    @Tool(name = "list_resume_templates",
        description = "列出当前用户可选用的已发布简历模板（含版式、分类、会员/免费、是否可用）。"
            + "本工具只返回数据、不出卡；要给用户挑模板时调 show_resume_templates。"
            + "选定的 templateId 再传给 create_resume 或 set_resume_template。",
        readOnly = true,
        concurrencySafe = true)
    public ToolResultBlock listResumeTemplates(AgentTurnContext ctx) {
        try {
            List<ResumeTemplateVO> templates = templateService.listPublished(ctx.userId());
            List<Map<String, Object>> rows = new ArrayList<>();
            for (ResumeTemplateVO item : templates) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("templateId", String.valueOf(item.id()));
                row.put("name", item.name());
                row.put("category", item.categoryName());
                row.put("description", item.description());
                row.put("tier", item.tier());
                row.put("recommended", item.recommended());
                row.put("usable", item.usable());
                row.put("layout", item.config() == null ? null : item.config().getLayout());
                rows.add(row);
            }
            return AgentToolResults.success(Map.of("templates", rows));
        } catch (Exception ex) {
            log.warn("读取简历模板失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "list_resume_templates");
        }
    }

    @Tool(name = "show_resume_templates",
        description = "把可选的简历模板做成卡片让用户挑。新建简历前必须先出这张卡、"
            + "等用户选定哪一套，再调 create_resume——不要自己替用户选模板。"
            + "非会员会看到开通会员的卡片。调用后本回合就结束。",
        readOnly = true,
        concurrencySafe = true,
        returnDirect = true)
    public ToolResultBlock showResumeTemplates(AgentTurnContext ctx) {
        try {
            if (!membershipService.isActive(ctx.userId())) {
                List<Map<String, Object>> commands = errors.membershipCard(ctx.userId(),
                    "AI 新建与改写简历是会员功能，开通后可以直接让 AI 按你选的模板起草。");
                return AgentToolResults.presented("AI 写简历需要会员，开通后我就能按你选的模板起草。", commands);
            }
            List<ResumeTemplateVO> templates = templateService.listPublished(ctx.userId());
            if (templates.isEmpty()) {
                return AgentToolResults.presented("暂时没有可用模板。", null);
            }
            List<Map<String, Object>> commands = AgentResumeCardBuilder.templates(templates,
                AgentA2ui.surfaceId("template-list"));
            return AgentToolResults.presented("已列出 " + templates.size() + " 套模板，选一套我就按它新建。", commands);
        } catch (Exception ex) {
            log.warn("展示简历模板失败：{}", ex.getMessage());
            return errors.failure(ex, ctx.userId(), "show_resume_templates");
        }
    }
}
