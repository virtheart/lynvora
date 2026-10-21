package com.virtheart.lynvora.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.entity.dto.ResumeCreateDTO;
import com.virtheart.lynvora.entity.vo.ApplicationVO;
import com.virtheart.lynvora.entity.vo.ResumeListItemVO;
import com.virtheart.lynvora.entity.vo.ResumeListVO;
import com.virtheart.lynvora.entity.vo.ResumeTemplateVO;
import com.virtheart.lynvora.entity.vo.ResumeVO;
import com.virtheart.lynvora.entity.vo.ResumeVersionItemVO;
import com.virtheart.lynvora.service.ApplicationService;
import com.virtheart.lynvora.service.MembershipService;
import com.virtheart.lynvora.service.ResumeQuotaService;
import com.virtheart.lynvora.service.ResumeService;
import com.virtheart.lynvora.service.ResumeTemplateService;
import com.virtheart.lynvora.service.impl.AgentRetrievalService.JobHit;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 会话可调用的简历与岗位闭环工具。
 *
 * <p>读工具放行，写工具全部走权限层 ASK：模型调用后整个回合暂停、弹确认卡片，
 * 用户确认后才执行。额度、所有权、可编辑状态和联系方式保护都在 {@link ResumeService}
 * 与 {@link ResumeQuotaService} 里收口，工具只负责把模型参数转成服务调用。
 *
 * <p>简历正文工具不返回手机号、邮箱与照片：模型不需要这些字段来改写内容，
 * 服务端也会在写入时保留原值。岗位与投递工具用于「匹配岗位 → 加入进展 → 定制简历」闭环。
 */
@Slf4j
@RequiredArgsConstructor
public class AgentResumeTools {

    private static final ObjectMapper objectMapper = new ObjectMapper();

    private final ResumeService resumeService;

    private final ResumeTemplateService templateService;

    private final ResumeQuotaService quotaService;

    private final MembershipService membershipService;

    private final ApplicationService applicationService;

    private final AgentRetrievalService retrieval;

    private final Long userId;

    private final Long conversationId;

    /** 把卡片命令推进当前回合的 SSE（由会话层注入） */
    private final Consumer<List<Map<String, Object>>> cardSink;

    // ------------------------------------------------------------------ 读

    @Tool(name = "list_resumes",
        description = "查询当前用户的全部简历与额度（会员可存 20 份，每份版本数会员不限、免费版 3 个）。"
            + "用户问“我有哪些简历/哪份简历怎么样了”时先调用，不要凭记忆回答。"
            + "返回 quota 与 resumes（resumeId、标题、模板、目标岗位、版本数、是否可编辑）。",
        readOnly = true,
        concurrencySafe = true)
    public String listResumes() {
        try {
            ResumeListVO list = resumeService.list(userId);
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
            if (!list.resumes().isEmpty()) {
                cardSink.accept(AgentResumeCardBuilder.resumeList(list.resumes(),
                    "resume-list-" + System.currentTimeMillis()));
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("quota", list.quota());
            result.put("resumes", rows);
            return objectMapper.writeValueAsString(result);
        } catch (Exception ex) {
            log.warn("查询简历失败：{}", ex.getMessage());
            return "查询简历失败：" + ex.getMessage();
        }
    }

    @Tool(name = "get_resume",
        description = "读取一份简历的完整结构化内容与版本概况。做改写、按岗位定制、检查缺什么之前必须调用。"
            + "入参 resumeId 来自 list_resumes；返回 data 字段可直接按 ResumeData 修改。"
            + "为保护隐私，返回内容不含手机号、邮箱与照片，写入时后端也会保留原值。",
        readOnly = true,
        concurrencySafe = true)
    public String getResume(
        @ToolParam(name = "resume_id", description = "简历 ID，来自 list_resumes") String resumeId) {
        try {
            Long id = parseId(resumeId);
            if (id == null) {
                return "缺少有效的 resume_id。先调用 list_resumes 拿到 ID。";
            }
            ResumeVO resume = resumeService.detail(userId, id);
            Map<String, Object> data = objectMapper.convertValue(resume.data(),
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
            return objectMapper.writeValueAsString(result);
        } catch (Exception ex) {
            log.warn("读取简历失败：{}", ex.getMessage());
            return "读取简历失败：" + ex.getMessage() + "。确认 resumeId 属于当前用户。";
        }
    }

    @Tool(name = "list_resume_versions",
        description = "列出某份简历的历史版本（版本号、类型、摘要、是否最新）。用户要回退或比较修改时先调用它，"
            + "再决定 rollback_resume 的目标版本号。",
        readOnly = true,
        concurrencySafe = true)
    public String listResumeVersions(
        @ToolParam(name = "resume_id", description = "简历 ID，来自 list_resumes") String resumeId) {
        try {
            Long id = parseId(resumeId);
            if (id == null) {
                return "缺少有效的 resume_id。先调用 list_resumes 拿到 ID。";
            }
            PageResult<ResumeVersionItemVO> page = resumeService.versions(userId, id, 1, 50);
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
            return objectMapper.writeValueAsString(Map.of(
                "resumeId", String.valueOf(id),
                "versions", rows));
        } catch (Exception ex) {
            log.warn("读取简历版本失败：{}", ex.getMessage());
            return "读取简历版本失败：" + ex.getMessage();
        }
    }

    @Tool(name = "list_resume_templates",
        description = "列出当前用户可选用的已发布简历模板（含版式、分类、会员/免费、是否可用）。"
            + "用户要新建简历、想换版式或问“有哪些模板”时调用；免费版只能用 free 模板。"
            + "选定后把 templateId 传给 create_resume 或 set_resume_template。",
        readOnly = true,
        concurrencySafe = true)
    public String listResumeTemplates() {
        try {
            List<ResumeTemplateVO> templates = templateService.listPublished(userId);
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
            if (!templates.isEmpty()) {
                cardSink.accept(AgentResumeCardBuilder.templates(templates,
                    "template-list-" + System.currentTimeMillis()));
            }
            return objectMapper.writeValueAsString(Map.of("templates", rows));
        } catch (Exception ex) {
            log.warn("读取简历模板失败：{}", ex.getMessage());
            return "读取简历模板失败：" + ex.getMessage();
        }
    }

    @Tool(name = "search_jobs",
        description = "检索 Lynvora 站内岗位库，用于岗位匹配与后续的投递/定制简历。"
            + "keywords 用空格分隔，最多 4 个（例如“前端 杭州”“数据分析”）；limit 默认 5、最多 8。"
            + "返回 jobId、公司、岗位、城市、学历、批次、截止时间和要求摘要。"
            + "拿到 jobId 后可 create_application 加入求职进展，再 create_resume 定制简历。",
        readOnly = true,
        concurrencySafe = true)
    public String searchJobs(
        @ToolParam(name = "keywords", description = "检索词，空格分隔，最多 4 个") String keywords,
        @ToolParam(name = "limit", description = "返回条数，默认 5，最多 8", required = false)
        Integer limit) {
        try {
            List<String> words = splitKeywords(keywords);
            if (words.isEmpty()) {
                return "缺少检索词。请给出岗位方向与城市，例如“前端 杭州”。";
            }
            int size = limit == null ? 5 : Math.max(1, Math.min(8, limit));
            List<JobHit> jobs = retrieval.searchJobs(words, size);
            if (jobs.isEmpty()) {
                return "站内岗位库没有命中。可以换个岗位方向或去掉城市再查；不要编造岗位。";
            }
            cardSink.accept(AgentJobCardBuilder.compose(jobs,
                "job-search-" + System.currentTimeMillis()));
            List<Map<String, Object>> rows = new ArrayList<>();
            for (JobHit job : jobs) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("jobId", String.valueOf(job.id()));
                row.put("title", job.title());
                row.put("company", job.company());
                row.put("city", job.city());
                row.put("education", job.education());
                row.put("batch", job.batch());
                row.put("deadline", job.deadline());
                row.put("requirements", job.requirements());
                rows.add(row);
            }
            return objectMapper.writeValueAsString(Map.of("jobs", rows));
        } catch (Exception ex) {
            log.warn("检索岗位失败：{}", ex.getMessage());
            return "检索岗位失败：" + ex.getMessage();
        }
    }

    // ------------------------------------------------------------------ 写

    @Tool(name = "create_resume",
        description = "新建一份简历。调用后不会立即生效：系统会弹确认卡片，用户点「确认写入」后才创建。"
            + "templateId 必填且来自 list_resume_templates；fill_from_profile=true 时先把个人信息写进简历"
            + "（推荐，联系方式由服务端从个人信息带入）。可带 position_id/application_id 记录目标岗位；"
            + "带 application_id 时新简历的最新版本会自动关联到这条投递。"
            + "创建后可以用 update_resume_data 或 update_resume_section 继续写入正文。",
        readOnly = false,
        concurrencySafe = false)
    public String createResume(
        @ToolParam(name = "template_id", description = "模板 ID，来自 list_resume_templates")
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
        String applicationId) {
        try {
            quotaService.assertCanUseAiWrite(userId);
            Long tid = parseId(templateId);
            if (tid == null) {
                return "缺少有效的 template_id。先调用 list_resume_templates 选一套模板。";
            }
            ResumeVO resume = resumeService.create(userId, new ResumeCreateDTO(
                title, tid, parseId(baseResumeId), Boolean.TRUE.equals(fillFromProfile),
                parseId(positionId), parseId(applicationId)));
            cardSink.accept(AgentResumeCardBuilder.resume(
                "resume-created-" + resume.id(), "简历已创建", resume,
                "可以继续补内容，或打开编辑器调整章节顺序与展示。"));
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", "created");
            result.put("resumeId", String.valueOf(resume.id()));
            result.put("title", resume.title());
            result.put("templateName", resume.templateName());
            result.put("target", resume.targetPositionLabel());
            result.put("versionCount", resume.versionCount());
            return objectMapper.writeValueAsString(result);
        } catch (Exception ex) {
            log.warn("AI 新建简历失败：{}", ex.getMessage());
            return "新建简历失败：" + ex.getMessage() + "。先确认模板可用且简历名额未满。";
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
    public String updateResumeSection(
        @ToolParam(name = "resume_id", description = "简历 ID，来自 list_resumes") String resumeId,
        @ToolParam(name = "section", description = "basic / intent / summary / educations / experiences / "
            + "projects / skills / awards / certificates") String section,
        @ToolParam(name = "payload", description = "该章节的新内容，JSON 字符串") String payload,
        @ToolParam(name = "summary", description = "一句话说明改了什么，给用户核对") String summary) {
        try {
            Long id = parseId(resumeId);
            if (id == null) {
                return "缺少有效的 resume_id。先调用 list_resumes 拿到 ID。";
            }
            ResumeVO resume = resumeService.aiUpdateSection(userId, id, section, payload, summary,
                conversationId);
            cardSink.accept(AgentResumeCardBuilder.resume(
                "resume-updated-" + System.currentTimeMillis(), "简历已更新", resume,
                summary == null || summary.isBlank() ? "已生成新版本，可随时回退。" : summary));
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", "updated");
            result.put("resumeId", String.valueOf(resume.id()));
            result.put("section", section);
            result.put("versionCount", resume.versionCount());
            return objectMapper.writeValueAsString(result);
        } catch (Exception ex) {
            log.warn("AI 更新简历章节失败：{}", ex.getMessage());
            return "更新简历失败：" + ex.getMessage() + "。按错误修正参数后再试。";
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
    public String updateResumeData(
        @ToolParam(name = "resume_id", description = "简历 ID，来自 list_resumes") String resumeId,
        @ToolParam(name = "data", description = "完整 ResumeData，JSON 字符串") String data,
        @ToolParam(name = "summary", description = "一句话说明改写内容，给用户核对") String summary) {
        try {
            Long id = parseId(resumeId);
            if (id == null) {
                return "缺少有效的 resume_id。先调用 list_resumes 拿到 ID。";
            }
            ResumeVO resume = resumeService.aiReplaceData(userId, id, data, summary, conversationId);
            cardSink.accept(AgentResumeCardBuilder.resume(
                "resume-updated-" + System.currentTimeMillis(), "简历已更新", resume,
                summary == null || summary.isBlank() ? "已按新内容生成版本，可随时回退。" : summary));
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", "updated");
            result.put("resumeId", String.valueOf(resume.id()));
            result.put("versionCount", resume.versionCount());
            return objectMapper.writeValueAsString(result);
        } catch (Exception ex) {
            log.warn("AI 重写简历失败：{}", ex.getMessage());
            return "重写简历失败：" + ex.getMessage() + "。按错误修正 data 后再试。";
        }
    }

    @Tool(name = "set_resume_template",
        description = "给已有简历更换模板。调用后需要用户确认。模板会替换版式与展示配置，已写的内容不会丢；"
            + "会在版本历史里留一条记录。templateId 来自 list_resume_templates，且必须可用（会员模板需会员）。",
        readOnly = false,
        concurrencySafe = false)
    public String setResumeTemplate(
        @ToolParam(name = "resume_id", description = "简历 ID") String resumeId,
        @ToolParam(name = "template_id", description = "目标模板 ID") String templateId) {
        try {
            Long id = parseId(resumeId);
            Long tid = parseId(templateId);
            if (id == null || tid == null) {
                return "缺少有效的 resume_id 或 template_id。";
            }
            ResumeVO resume = resumeService.aiSetTemplate(userId, id, tid, conversationId);
            cardSink.accept(AgentResumeCardBuilder.resume(
                "resume-template-" + System.currentTimeMillis(), "模板已更换", resume,
                "已生成新版本；内容没有变化，只换了版式。"));
            return objectMapper.writeValueAsString(Map.of(
                "status", "updated",
                "resumeId", String.valueOf(resume.id()),
                "templateName", resume.templateName()));
        } catch (Exception ex) {
            log.warn("AI 更换模板失败：{}", ex.getMessage());
            return "更换模板失败：" + ex.getMessage();
        }
    }

    @Tool(name = "save_resume_version",
        description = "把当前草稿保存为一个新版本。调用后需要用户确认。AI 的正文写入本身已经自动生成版本，"
            + "只有用户手动改过草稿、需要固化当前内容时才调用。",
        readOnly = false,
        concurrencySafe = false)
    public String saveResumeVersion(
        @ToolParam(name = "resume_id", description = "简历 ID") String resumeId,
        @ToolParam(name = "summary", description = "版本说明，可空", required = false) String summary) {
        try {
            Long id = parseId(resumeId);
            if (id == null) {
                return "缺少有效的 resume_id。";
            }
            ResumeVO resume = resumeService.aiSaveVersion(userId, id, summary, conversationId);
            return objectMapper.writeValueAsString(Map.of(
                "status", "saved",
                "resumeId", String.valueOf(resume.id()),
                "versionCount", resume.versionCount()));
        } catch (Exception ex) {
            log.warn("保存简历版本失败：{}", ex.getMessage());
            return "保存版本失败：" + ex.getMessage();
        }
    }

    @Tool(name = "rollback_resume",
        description = "把简历回退到指定历史版本。调用后需要用户确认。回退会生成一条新的回退版本，"
            + "原版本仍然保留。versionNo 先用 list_resume_versions 查。",
        readOnly = false,
        concurrencySafe = false)
    public String rollbackResume(
        @ToolParam(name = "resume_id", description = "简历 ID") String resumeId,
        @ToolParam(name = "version_no", description = "要回退到的版本号") Integer versionNo) {
        try {
            Long id = parseId(resumeId);
            if (id == null || versionNo == null || versionNo < 1) {
                return "缺少有效的 resume_id 或 version_no。先调用 list_resume_versions。";
            }
            ResumeVO resume = resumeService.aiRollback(userId, id, versionNo, conversationId);
            cardSink.accept(AgentResumeCardBuilder.resume(
                "resume-rollback-" + System.currentTimeMillis(), "已回退到 v" + versionNo, resume,
                "回退也生成了一条新版本，原来的历史版本仍在。"));
            return objectMapper.writeValueAsString(Map.of(
                "status", "rolled_back",
                "resumeId", String.valueOf(resume.id()),
                "versionNo", versionNo,
                "versionCount", resume.versionCount()));
        } catch (Exception ex) {
            log.warn("回退简历失败：{}", ex.getMessage());
            return "回退失败：" + ex.getMessage();
        }
    }

    @Tool(name = "import_resume_profile",
        description = "把个人信息导入简历的指定章节（替换选中章节，不是合并），并生成一个版本。调用后需要用户确认。"
            + "sections 用逗号分隔，可选：intent, summary, educations, experiences, skills；传 all 表示全部。"
            + "只导入个人信息里已有的内容。",
        readOnly = false,
        concurrencySafe = false)
    public String importResumeProfile(
        @ToolParam(name = "resume_id", description = "简历 ID") String resumeId,
        @ToolParam(name = "sections", description = "intent, summary, educations, experiences, skills 或 all")
        String sections) {
        try {
            Long id = parseId(resumeId);
            if (id == null) {
                return "缺少有效的 resume_id。";
            }
            List<String> keys = parseSections(sections);
            if (keys.isEmpty()) {
                return "没有可导入的章节。可用：intent / summary / educations / experiences / skills / all。";
            }
            ResumeVO resume = resumeService.aiImportProfile(userId, id, keys, conversationId);
            cardSink.accept(AgentResumeCardBuilder.resume(
                "resume-import-" + System.currentTimeMillis(), "个人信息已导入", resume,
                "导入只替换选中章节，已生成可回退的版本。"));
            return objectMapper.writeValueAsString(Map.of(
                "status", "imported",
                "resumeId", String.valueOf(resume.id()),
                "sections", keys,
                "versionCount", resume.versionCount()));
        } catch (Exception ex) {
            log.warn("AI 导入个人信息失败：{}", ex.getMessage());
            return "导入个人信息失败：" + ex.getMessage();
        }
    }

    @Tool(name = "duplicate_resume",
        description = "复制一份简历（连同内容与模板），用于按不同岗位维护多个版本。调用后需要用户确认。"
            + "会占用一个简历名额。",
        readOnly = false,
        concurrencySafe = false)
    public String duplicateResume(
        @ToolParam(name = "resume_id", description = "要复制的简历 ID") String resumeId,
        @ToolParam(name = "title", description = "新简历标题，可空", required = false) String title) {
        try {
            Long id = parseId(resumeId);
            if (id == null) {
                return "缺少有效的 resume_id。";
            }
            ResumeVO resume = resumeService.aiDuplicate(userId, id, title);
            cardSink.accept(AgentResumeCardBuilder.resume(
                "resume-copy-" + resume.id(), "已复制简历", resume, "可以继续按新岗位调整内容。"));
            return objectMapper.writeValueAsString(Map.of(
                "status", "created",
                "resumeId", String.valueOf(resume.id()),
                "title", resume.title()));
        } catch (Exception ex) {
            log.warn("AI 复制简历失败：{}", ex.getMessage());
            return "复制简历失败：" + ex.getMessage();
        }
    }

    @Tool(name = "delete_resume",
        description = "删除一份简历及其全部版本。调用后需要用户确认，确认后不可恢复。"
            + "已关联的投递记录会保留简历标题快照。用户明确要求删除时才调用，不要主动建议删除。",
        readOnly = false,
        concurrencySafe = false)
    public String deleteResume(
        @ToolParam(name = "resume_id", description = "要删除的简历 ID") String resumeId) {
        try {
            Long id = parseId(resumeId);
            if (id == null) {
                return "缺少有效的 resume_id。";
            }
            resumeService.aiRemove(userId, id);
            return objectMapper.writeValueAsString(Map.of(
                "status", "deleted",
                "resumeId", String.valueOf(id)));
        } catch (Exception ex) {
            log.warn("AI 删除简历失败：{}", ex.getMessage());
            return "删除简历失败：" + ex.getMessage();
        }
    }

    @Tool(name = "create_application",
        description = "把岗位库里的一个岗位加入求职进展（首条事件为「已投递」）。调用后需要用户确认。"
            + "positionId 必须来自 search_jobs；同一个岗位不能重复记录。免费版最多记 10 条投递。"
            + "记录后可以 create_resume 带 application_id 定制简历。",
        readOnly = false,
        concurrencySafe = false)
    public String createApplication(
        @ToolParam(name = "position_id", description = "岗位 ID，来自 search_jobs") String positionId) {
        try {
            Long id = parseId(positionId);
            if (id == null) {
                return "缺少有效的 position_id。先调用 search_jobs 找到岗位。";
            }
            ApplicationVO app = applicationService.create(userId, id,
                membershipService.isActive(userId));
            cardSink.accept(AgentResumeCardBuilder.applicationCreated(
                "application-" + app.id(), app.id(), app.company() + " · " + app.role()));
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", "created");
            result.put("applicationId", String.valueOf(app.id()));
            result.put("company", app.company());
            result.put("role", app.role());
            result.put("stage", "applied");
            return objectMapper.writeValueAsString(result);
        } catch (Exception ex) {
            log.warn("AI 记录投递失败：{}", ex.getMessage());
            return "记录投递失败：" + ex.getMessage();
        }
    }

    @Tool(name = "link_application_resume",
        description = "把一份简历的某个版本关联到一条投递记录（不传 versionNo 取最新版本）。调用后需要用户确认。"
            + "只改投递上的引用，不改简历内容；用户想“这条投递用这份简历”时调用。",
        readOnly = false,
        concurrencySafe = false)
    public String linkApplicationResume(
        @ToolParam(name = "application_id", description = "投递记录 ID") String applicationId,
        @ToolParam(name = "resume_id", description = "简历 ID") String resumeId,
        @ToolParam(name = "version_no", description = "版本号；不传取最新版本", required = false)
        Integer versionNo) {
        try {
            Long appId = parseId(applicationId);
            Long rid = parseId(resumeId);
            if (appId == null || rid == null) {
                return "缺少有效的 application_id 或 resume_id。";
            }
            ApplicationVO app = resumeService.linkApplication(userId, appId, rid, versionNo);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", "linked");
            result.put("applicationId", String.valueOf(app.id()));
            result.put("resumeId", String.valueOf(app.resumeId()));
            result.put("resumeTitle", app.resumeTitle());
            result.put("versionNo", versionNo);
            return objectMapper.writeValueAsString(result);
        } catch (Exception ex) {
            log.warn("AI 关联简历失败：{}", ex.getMessage());
            return "关联简历失败：" + ex.getMessage();
        }
    }

    // ------------------------------------------------------------------ 工具函数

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

    private static List<String> splitKeywords(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        List<String> words = new ArrayList<>();
        for (String part : value.trim().split("[\\s,，、]+")) {
            if (!part.isBlank()) {
                words.add(part.trim().toLowerCase(Locale.ROOT));
            }
            if (words.size() >= 4) {
                break;
            }
        }
        return words;
    }

    private static List<String> parseSections(String value) {
        if (value == null || value.isBlank() || "all".equalsIgnoreCase(value.trim())) {
            return List.of("intent", "summary", "educations", "experiences", "skills");
        }
        List<String> keys = new ArrayList<>();
        for (String part : value.trim().toLowerCase(Locale.ROOT).split("[\\s,，、]+")) {
            if (part.isBlank()) {
                continue;
            }
            if ("all".equals(part)) {
                return List.of("intent", "summary", "educations", "experiences", "skills");
            }
            if (List.of("intent", "summary", "educations", "experiences", "skills").contains(part)
                && !keys.contains(part)) {
                keys.add(part);
            }
        }
        return keys;
    }
}
