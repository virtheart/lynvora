package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.exception.ResumeAccessException;
import com.virtheart.lynvora.core.resume.ResumeData;
import com.virtheart.lynvora.core.resume.ResumeDataSanitizer;
import com.virtheart.lynvora.core.resume.ResumeJson;
import com.virtheart.lynvora.core.resume.ResumePresentation;
import com.virtheart.lynvora.core.resume.ResumeSections;
import com.virtheart.lynvora.core.resume.ResumeTemplateSnapshot;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.core.web.Pages;
import com.virtheart.lynvora.entity.VhApplication;
import com.virtheart.lynvora.entity.VhCompany;
import com.virtheart.lynvora.entity.VhFile;
import com.virtheart.lynvora.entity.VhPosition;
import com.virtheart.lynvora.entity.VhResume;
import com.virtheart.lynvora.entity.VhResumeTemplate;
import com.virtheart.lynvora.entity.VhResumeVersion;
import com.virtheart.lynvora.entity.dto.ResumeCreateDTO;
import com.virtheart.lynvora.entity.dto.ResumeSaveDTO;
import com.virtheart.lynvora.entity.vo.ApplicationVO;
import com.virtheart.lynvora.entity.vo.ResumeListItemVO;
import com.virtheart.lynvora.entity.vo.ResumeListVO;
import com.virtheart.lynvora.entity.vo.ResumeQuotaVO;
import com.virtheart.lynvora.entity.vo.ResumeVO;
import com.virtheart.lynvora.entity.vo.ResumeVersionItemVO;
import com.virtheart.lynvora.entity.vo.ResumeVersionVO;
import com.virtheart.lynvora.mapper.VhApplicationMapper;
import com.virtheart.lynvora.mapper.VhCompanyMapper;
import com.virtheart.lynvora.mapper.VhFileMapper;
import com.virtheart.lynvora.mapper.VhPositionMapper;
import com.virtheart.lynvora.mapper.VhResumeMapper;
import com.virtheart.lynvora.mapper.VhResumeVersionMapper;
import com.virtheart.lynvora.service.ApplicationService;
import com.virtheart.lynvora.service.ResumeQuotaService;
import com.virtheart.lynvora.service.ResumeService;
import com.virtheart.lynvora.service.ResumeTemplateService;
import com.virtheart.lynvora.service.VhFileService;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 简历写入的唯一实现。人工接口与 AI 工具共用这里：
 * 额度判断、归属校验、版本号生成、联系方式保护都在这一层收口，控制器不重复。
 */
@Service
@RequiredArgsConstructor
public class ResumeServiceImpl implements ResumeService {

    private static final Set<String> PHOTO_TYPES = Set.of("image/jpeg", "image/png", "image/webp");
    private static final Set<String> BASIC_FIELDS = Set.of("name", "city", "jobStatus", "graduationYear");
    private static final Set<String> INTENT_FIELDS = Set.of("targetRole", "targetCity", "expectedSalary");

    private final VhResumeMapper resumeMapper;
    private final VhResumeVersionMapper versionMapper;
    private final VhApplicationMapper applicationMapper;
    private final VhPositionMapper positionMapper;
    private final VhCompanyMapper companyMapper;
    private final VhFileMapper fileMapper;
    private final ResumeTemplateService templateService;
    private final ResumeQuotaService quotaService;
    private final ResumeProfileMapper profileMapper;
    private final ApplicationService applicationService;
    private final VhFileService fileService;

    @Override
    public ResumeListVO list(Long userId) {
        ResumeQuotaVO quota = quotaService.quota(userId);
        List<VhResume> rows = resumeMapper.selectList(Wrappers.<VhResume>lambdaQuery()
            .eq(VhResume::getUserId, userId)
            .orderByDesc(VhResume::getUpdateTime)
            .orderByDesc(VhResume::getId));
        List<ResumeListItemVO> items = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            // 免费/到期用户只有最近编辑的一份可改；列表已按更新时间倒序，第一份即那一份
            items.add(toListItem(rows.get(i), quota.member() || i == 0));
        }
        return new ResumeListVO(quota, items);
    }

    @Override
    public ResumeVO detail(Long userId, Long id) {
        return toVO(userId, requireOwned(userId, id));
    }

    @Override
    @Transactional
    public ResumeVO create(Long userId, ResumeCreateDTO dto) {
        quotaService.assertCanCreate(userId);
        VhResumeTemplate template = templateService.requirePublished(dto.templateId());
        quotaService.assertCanUseTemplate(userId, template);
        ResumeTemplateSnapshot snapshot = templateService.snapshot(template);

        Target target = resolveTarget(userId, dto.positionId(), dto.applicationId());
        ResumeData data = new ResumeData();
        String presentationJson = null;
        String title = truncate(dto.title(), 80);

        if (dto.baseResumeId() != null) {
            VhResume base = requireOwned(userId, dto.baseResumeId());
            data = ResumeJson.parseDataJson(base.getDataJson());
            presentationJson = base.getPresentationJson();
            if (title.isEmpty()) {
                title = truncate(base.getTitle() + "（副本）", 80);
            }
            if (target.positionId() == null) {
                target = new Target(base.getTargetPositionId(), base.getTargetPositionLabel(), null, null);
            }
        } else if (Boolean.TRUE.equals(dto.fillFromProfile())) {
            profileMapper.applyAll(userId, data);
        }
        if (!photoAvailable(userId, data.getPhoto())) {
            data.setPhoto("");
        }

        VhResume resume = new VhResume();
        resume.setUserId(userId);
        resume.setTitle(title.isEmpty() ? "我的简历" : title);
        resume.setTemplateId(template.getId());
        resume.setTemplateSnapshot(ResumeJson.write(snapshot));
        resume.setDataJson(ResumeJson.write(data));
        resume.setPresentationJson(presentationJson == null
            ? ResumeJson.write(ResumeDataSanitizer.defaultPresentation(snapshot.getConfig()))
            : presentationJson);
        resume.setTargetPositionId(target.positionId());
        resume.setTargetPositionLabel(blankToNull(truncate(target.label(), 160)));
        resume.setRevision(0);
        resume.setLastVersionNo(0);
        resume.setDraftDirty(0);
        resumeMapper.insert(resume);

        VhResumeVersion version = appendVersion(resume, "create", "创建简历", null, null);
        if (target.applicationId() != null) {
            applicationService.bindResume(userId, target.applicationId(), resume.getId(), version.getId(),
                resume.getTitle());
        }
        return detail(userId, resume.getId());
    }

    @Override
    @Transactional
    public ResumeVO saveDraft(Long userId, Long id, ResumeSaveDTO dto) {
        VhResume resume = lockedOwned(userId, id);
        assertEditable(userId, resume);
        ResumeData data = ResumeJson.parseData(dto.data());
        ResumePresentation presentation = ResumeJson.parsePresentation(dto.presentation());
        String dataJson = ResumeJson.write(data);
        String presentationJson = ResumeJson.write(presentation);
        if (dataJson.equals(resume.getDataJson()) && presentationJson.equals(resume.getPresentationJson())) {
            // 自动保存重复触发时不推进 revision，免得没改内容也亮起“有未保存修改”
            return detail(userId, id);
        }
        String previousPhoto = ResumeJson.parseDataJson(resume.getDataJson()).getPhoto();
        if (!data.getPhoto().equals(previousPhoto) && !photoAvailable(userId, data.getPhoto())) {
            throw ResumeDataSanitizer.invalid("photo 文件不存在或不可用");
        }
        if (number(dto.revision()) != number(resume.getRevision())) {
            throw new BizException(409, "简历已在其他页面更新，请刷新后重试");
        }
        writeDraft(resume, dataJson, presentationJson, number(resume.getRevision()));
        return detail(userId, id);
    }

    @Override
    @Transactional
    public ResumeVO rename(Long userId, Long id, String title) {
        VhResume resume = lockedOwned(userId, id);
        assertEditable(userId, resume);
        String value = title == null || title.isBlank() ? "我的简历" : truncate(title.trim(), 80);
        if (value.equals(resume.getTitle())) {
            return detail(userId, id);
        }
        resumeMapper.update(null, Wrappers.<VhResume>lambdaUpdate()
            .eq(VhResume::getId, resume.getId())
            .set(VhResume::getTitle, value));
        return detail(userId, id);
    }

    @Override
    @Transactional
    public void remove(Long userId, Long id) {
        VhResume resume = requireOwned(userId, id);
        // 逻辑删除；投递里的 resume_id 不清空，标题快照保留，前端按“简历是否还在”置灰入口
        versionMapper.delete(Wrappers.<VhResumeVersion>lambdaQuery()
            .eq(VhResumeVersion::getResumeId, resume.getId()));
        resumeMapper.deleteById(resume.getId());
    }

    @Override
    @Transactional
    public ResumeVO duplicate(Long userId, Long id, String title) {
        quotaService.assertCanCreate(userId);
        VhResume source = requireOwned(userId, id);
        VhResume copy = new VhResume();
        copy.setUserId(userId);
        copy.setTitle(title == null || title.isBlank()
            ? truncate(source.getTitle() + "（副本）", 80) : truncate(title, 80));
        copy.setTemplateId(source.getTemplateId());
        copy.setTemplateSnapshot(source.getTemplateSnapshot());
        copy.setDataJson(source.getDataJson());
        copy.setPresentationJson(source.getPresentationJson());
        copy.setTargetPositionId(source.getTargetPositionId());
        copy.setTargetPositionLabel(source.getTargetPositionLabel());
        copy.setRevision(0);
        copy.setLastVersionNo(0);
        copy.setDraftDirty(0);
        resumeMapper.insert(copy);
        appendVersion(copy, "create", "复制自《" + source.getTitle() + "》", null, null);
        return detail(userId, copy.getId());
    }

    @Override
    public PageResult<ResumeVersionItemVO> versions(Long userId, Long id, long pageNum, long pageSize) {
        VhResume resume = requireOwned(userId, id);
        Page<VhResumeVersion> page = versionMapper.selectPage(
            new Page<>(Pages.pageNum(pageNum), Pages.pageSize(pageSize)),
            Wrappers.<VhResumeVersion>lambdaQuery()
                .eq(VhResumeVersion::getResumeId, id)
                .orderByDesc(VhResumeVersion::getVersionNo));
        int latest = number(resume.getLastVersionNo());
        List<ResumeVersionItemVO> items = page.getRecords().stream()
            .map(row -> new ResumeVersionItemVO(number(row.getVersionNo()), row.getChangeType(),
                row.getChangeSummary(), row.getSourceVersionNo(), row.getCreateTime(),
                number(row.getVersionNo()) == latest))
            .toList();
        return PageResult.of(page, items);
    }

    @Override
    public ResumeVersionVO version(Long userId, Long id, int versionNo) {
        requireOwned(userId, id);
        return toVersionVO(requireVersion(id, versionNo));
    }

    @Override
    @Transactional
    public ResumeVO saveVersion(Long userId, Long id, String changeSummary) {
        return saveVersionInternal(userId, id, changeSummary, "manual", null);
    }

    @Override
    @Transactional
    public ResumeVO rollback(Long userId, Long id, int versionNo) {
        return rollbackInternal(userId, id, versionNo, null);
    }

    @Override
    @Transactional
    public ResumeVO setTemplate(Long userId, Long id, Long templateId) {
        return changeTemplateInternal(userId, id, templateId, null);
    }

    @Override
    @Transactional
    public ResumeVO importProfile(Long userId, Long id, List<String> sections) {
        return importProfileInternal(userId, id, sections, "import", null);
    }

    @Override
    @Transactional
    public ResumeVO aiImportProfile(Long userId, Long id, List<String> sections, Long conversationId) {
        quotaService.assertCanUseAiWrite(userId);
        return importProfileInternal(userId, id, sections, "ai", conversationId);
    }

    private ResumeVO importProfileInternal(Long userId, Long id, List<String> sections,
                                           String changeType, Long conversationId) {
        VhResume resume = lockedOwned(userId, id);
        assertEditable(userId, resume);
        ResumeData data = ResumeJson.parseDataJson(resume.getDataJson());
        List<String> applied = profileMapper.apply(userId, data, sections);
        if (applied.isEmpty()) {
            throw new BizException(400, "个人信息里没有可导入的内容");
        }
        quotaService.assertCanAddVersion(userId, resume);
        writeDraft(resume, ResumeJson.write(data), resume.getPresentationJson(), number(resume.getRevision()));
        appendVersion(resume, changeType, "从个人信息填充：" + String.join("、", applied), null,
            conversationId);
        return detail(userId, id);
    }

    @Override
    @Transactional
    public ApplicationVO linkApplication(Long userId, Long applicationId, Long resumeId, Integer versionNo) {
        VhResume resume = requireOwned(userId, resumeId);
        VhResumeVersion version = versionNo == null
            ? versionMapper.selectOne(Wrappers.<VhResumeVersion>lambdaQuery()
                .eq(VhResumeVersion::getResumeId, resumeId)
                .orderByDesc(VhResumeVersion::getVersionNo)
                .last("LIMIT 1"))
            : requireVersion(resumeId, versionNo);
        if (version == null) {
            throw BizException.notFound("简历还没有版本，无法关联投递");
        }
        return applicationService.bindResume(userId, applicationId, resume.getId(), version.getId(),
            resume.getTitle());
    }

    @Override
    public VhResume requireOwned(Long userId, Long id) {
        VhResume resume = id == null ? null : resumeMapper.selectById(id);
        if (resume == null || !userId.equals(resume.getUserId())) {
            throw BizException.notFound("简历不存在");
        }
        return resume;
    }

    @Override
    @Transactional
    public ResumeVO aiUpdateSection(Long userId, Long id, String section, String payloadJson, String summary,
                                    Long conversationId) {
        quotaService.assertCanUseAiWrite(userId);
        VhResume resume = lockedOwned(userId, id);
        assertEditable(userId, resume);
        ResumeData updated = mergeSection(ResumeJson.parseDataJson(resume.getDataJson()), section, payloadJson);
        String dataJson = ResumeJson.write(updated);
        if (dataJson.equals(resume.getDataJson())) {
            throw new BizException(409, "内容没有变化");
        }
        quotaService.assertCanAddVersion(userId, resume);
        writeDraft(resume, dataJson, resume.getPresentationJson(), number(resume.getRevision()));
        appendVersion(resume, "ai", summaryText(summary, "AI 更新" + sectionLabel(section)), null, conversationId);
        return detail(userId, id);
    }

    @Override
    @Transactional
    public ResumeVO aiReplaceData(Long userId, Long id, String dataJson, String summary, Long conversationId) {
        quotaService.assertCanUseAiWrite(userId);
        VhResume resume = lockedOwned(userId, id);
        assertEditable(userId, resume);
        ResumeData current = ResumeJson.parseDataJson(resume.getDataJson());
        ResumeData incoming = ResumeJson.parseDataJson(dataJson);
        // AI 不掌握联系方式与照片：无论模型传了什么，都保留服务端现值
        incoming.setPhoto(current.getPhoto());
        incoming.setPhone(current.getPhone());
        incoming.setEmail(current.getEmail());
        if (incoming.getName().isEmpty()) {
            incoming.setName(current.getName());
        }
        String merged = ResumeJson.write(incoming);
        if (merged.equals(resume.getDataJson())) {
            throw new BizException(409, "内容没有变化");
        }
        quotaService.assertCanAddVersion(userId, resume);
        writeDraft(resume, merged, resume.getPresentationJson(), number(resume.getRevision()));
        appendVersion(resume, "ai", summaryText(summary, "AI 重写简历内容"), null, conversationId);
        return detail(userId, id);
    }

    @Override
    @Transactional
    public ResumeVO aiSaveVersion(Long userId, Long id, String summary, Long conversationId) {
        quotaService.assertCanUseAiWrite(userId);
        return saveVersionInternal(userId, id, summary, "ai", conversationId);
    }

    @Override
    @Transactional
    public ResumeVO aiSetTemplate(Long userId, Long id, Long templateId, Long conversationId) {
        quotaService.assertCanUseAiWrite(userId);
        return changeTemplateInternal(userId, id, templateId, conversationId);
    }

    @Override
    @Transactional
    public ResumeVO aiRollback(Long userId, Long id, int versionNo, Long conversationId) {
        quotaService.assertCanUseAiWrite(userId);
        return rollbackInternal(userId, id, versionNo, conversationId);
    }

    @Override
    @Transactional
    public ResumeVO aiDuplicate(Long userId, Long id, String title) {
        quotaService.assertCanUseAiWrite(userId);
        return duplicate(userId, id, title);
    }

    @Override
    @Transactional
    public void aiRemove(Long userId, Long id) {
        quotaService.assertCanUseAiWrite(userId);
        remove(userId, id);
    }

    private ResumeVO saveVersionInternal(Long userId, Long id, String summary, String type, Long conversationId) {
        VhResume resume = lockedOwned(userId, id);
        assertEditable(userId, resume);
        if (!Integer.valueOf(1).equals(resume.getDraftDirty())) {
            throw new BizException(409, "当前没有未保存为版本的修改");
        }
        quotaService.assertCanAddVersion(userId, resume);
        appendVersion(resume, type, summaryText(summary, "手动保存"), null, conversationId);
        return detail(userId, id);
    }

    private ResumeVO rollbackInternal(Long userId, Long id, int versionNo, Long conversationId) {
        VhResume resume = lockedOwned(userId, id);
        assertEditable(userId, resume);
        VhResumeVersion target = requireVersion(id, versionNo);
        quotaService.assertCanAddVersion(userId, resume);

        int revision = number(resume.getRevision());
        int rows = resumeMapper.update(null, Wrappers.<VhResume>lambdaUpdate()
            .eq(VhResume::getId, resume.getId())
            .eq(VhResume::getRevision, revision)
            .set(VhResume::getDataJson, target.getDataJson())
            .set(VhResume::getPresentationJson, target.getPresentationJson())
            .set(VhResume::getTemplateId, target.getTemplateId())
            .set(VhResume::getTemplateSnapshot, target.getTemplateSnapshot())
            .set(VhResume::getRevision, revision + 1));
        if (rows == 0) {
            throw new BizException(409, "简历已在其他页面更新，请刷新后重试");
        }
        resume.setDataJson(target.getDataJson());
        resume.setPresentationJson(target.getPresentationJson());
        resume.setTemplateId(target.getTemplateId());
        resume.setTemplateSnapshot(target.getTemplateSnapshot());
        resume.setRevision(revision + 1);

        appendVersion(resume, "rollback", "回退到 v" + versionNo, versionNo, conversationId);
        return detail(userId, id);
    }

    private ResumeVO changeTemplateInternal(Long userId, Long id, Long templateId, Long conversationId) {
        VhResume resume = lockedOwned(userId, id);
        assertEditable(userId, resume);
        if (templateId == null) {
            throw new BizException(400, "请选择模板");
        }
        if (templateId.equals(resume.getTemplateId())) {
            throw new BizException(409, "已经使用这套模板");
        }
        VhResumeTemplate template = templateService.requirePublished(templateId);
        quotaService.assertCanUseTemplate(userId, template);
        quotaService.assertCanAddVersion(userId, resume);

        String oldName = templateName(resume.getTemplateSnapshot());
        ResumeTemplateSnapshot snapshot = templateService.snapshot(template);
        int revision = number(resume.getRevision());
        int rows = resumeMapper.update(null, Wrappers.<VhResume>lambdaUpdate()
            .eq(VhResume::getId, resume.getId())
            .eq(VhResume::getRevision, revision)
            .set(VhResume::getTemplateId, template.getId())
            .set(VhResume::getTemplateSnapshot, ResumeJson.write(snapshot))
            .set(VhResume::getRevision, revision + 1));
        if (rows == 0) {
            throw new BizException(409, "简历已在其他页面更新，请刷新后重试");
        }
        resume.setTemplateId(template.getId());
        resume.setTemplateSnapshot(ResumeJson.write(snapshot));
        resume.setRevision(revision + 1);

        appendVersion(resume, "template", "更换模板：" + oldName + " → " + template.getName(), null,
            conversationId);
        return detail(userId, id);
    }

    private void writeDraft(VhResume resume, String dataJson, String presentationJson, int expectedRevision) {
        int rows = resumeMapper.update(null, Wrappers.<VhResume>lambdaUpdate()
            .eq(VhResume::getId, resume.getId())
            .eq(VhResume::getUserId, resume.getUserId())
            .eq(VhResume::getRevision, expectedRevision)
            .set(VhResume::getDataJson, dataJson)
            .set(VhResume::getPresentationJson, presentationJson)
            .set(VhResume::getRevision, expectedRevision + 1)
            .set(VhResume::getDraftDirty, 1));
        if (rows == 0) {
            throw new BizException(409, "简历已在其他页面更新，请刷新后重试");
        }
        resume.setDataJson(dataJson);
        resume.setPresentationJson(presentationJson);
        resume.setRevision(expectedRevision + 1);
        resume.setDraftDirty(1);
    }

    private VhResumeVersion appendVersion(VhResume resume, String type, String summary,
                                          Integer sourceVersionNo, Long conversationId) {
        int versionNo = number(resume.getLastVersionNo()) + 1;
        VhResumeVersion version = new VhResumeVersion();
        version.setResumeId(resume.getId());
        version.setVersionNo(versionNo);
        version.setDataJson(resume.getDataJson());
        version.setPresentationJson(resume.getPresentationJson());
        version.setTemplateId(resume.getTemplateId());
        version.setTemplateSnapshot(resume.getTemplateSnapshot());
        version.setChangeType(type);
        version.setChangeSummary(summary);
        version.setSourceVersionNo(sourceVersionNo);
        version.setSourceConversationId(conversationId);
        versionMapper.insert(version);

        int revision = number(resume.getRevision()) + 1;
        int rows = resumeMapper.update(null, Wrappers.<VhResume>lambdaUpdate()
            .eq(VhResume::getId, resume.getId())
            .set(VhResume::getLastVersionNo, versionNo)
            .set(VhResume::getDraftDirty, 0)
            .set(VhResume::getRevision, revision));
        if (rows == 0) {
            throw new BizException(409, "简历已变更，请重试");
        }
        resume.setLastVersionNo(versionNo);
        resume.setDraftDirty(0);
        resume.setRevision(revision);
        return version;
    }

    private ResumeData mergeSection(ResumeData current, String section, String payloadJson) {
        String key = section == null ? "" : section.trim().toLowerCase(Locale.ROOT);
        if (key.isEmpty()) {
            throw new BizException(400, "请指定要写入的章节");
        }
        if (payloadJson == null || payloadJson.isBlank()) {
            throw new BizException(400, "章节内容不能为空");
        }
        JsonNode payload = ResumeJson.readTree(payloadJson, "section");
        ObjectNode merged = (ObjectNode) ResumeJson.tree(current).deepCopy();
        switch (key) {
            case "basic", "profile", "header" ->
                copyFields(merged, unwrapAny(payload, "basic", "profile", "header"), BASIC_FIELDS);
            case ResumeSections.INTENT ->
                copyFields(merged, unwrapAny(payload, "intent"), INTENT_FIELDS);
            case ResumeSections.SUMMARY -> merged.set("summary", textNode(payload, "summary"));
            case ResumeSections.EDUCATIONS, ResumeSections.EXPERIENCES, ResumeSections.PROJECTS,
                 ResumeSections.SKILLS, ResumeSections.AWARDS, ResumeSections.CERTIFICATES ->
                merged.set(key, listNode(payload, key));
            default -> throw new BizException(400, "AI 不支持写入章节：" + section);
        }
        return ResumeJson.parseData(merged);
    }

    private static JsonNode unwrapAny(JsonNode payload, String... keys) {
        for (String key : keys) {
            JsonNode nested = payload.get(key);
            if (nested != null && !nested.isNull()) {
                return nested;
            }
        }
        return payload;
    }

    private static void copyFields(ObjectNode merged, JsonNode source, Set<String> fields) {
        if (source == null || !source.isObject()) {
            throw new BizException(400, "章节内容必须是对象");
        }
        boolean touched = false;
        for (String field : fields) {
            JsonNode value = source.get(field);
            if (value != null && !value.isNull()) {
                merged.set(field, value);
                touched = true;
            }
        }
        if (!touched) {
            throw new BizException(400, "没有可写入的字段");
        }
    }

    private static JsonNode textNode(JsonNode payload, String field) {
        JsonNode value = payload.isTextual() ? payload : payload.get(field);
        if (value == null || !value.isTextual()) {
            throw new BizException(400, field + " 必须是字符串");
        }
        return value;
    }

    private static JsonNode listNode(JsonNode payload, String key) {
        if (payload.isArray()) {
            return payload;
        }
        JsonNode value = payload.get(key);
        if (value != null && value.isArray()) {
            return value;
        }
        throw new BizException(400, "章节内容必须是数组：" + key);
    }

    private Target resolveTarget(Long userId, Long positionId, Long applicationId) {
        if (applicationId != null) {
            VhApplication app = applicationMapper.selectById(applicationId);
            if (app == null || !userId.equals(app.getUserId())) {
                throw BizException.notFound("投递记录不存在");
            }
            if (positionId != null && !positionId.equals(app.getPositionId())) {
                throw new BizException(400, "岗位与投递记录不匹配");
            }
            // 一个岗位只对应一份简历：投递已有存活简历时，只能改那一份，不能借新建/复制绕开
            if (app.getResumeId() != null && resumeMapper.selectById(app.getResumeId()) != null) {
                String title = app.getResumeTitle() == null || app.getResumeTitle().isBlank()
                    ? "简历 #" + app.getResumeId() : "《" + app.getResumeTitle() + "》";
                throw new BizException(409, "这条投递已关联" + title + "（resumeId=" + app.getResumeId()
                    + "），一个岗位只能对应一份简历；请直接修改这份简历，不要再新建或复制。");
            }
            return new Target(app.getPositionId(), join(app.getCompany(), app.getRole()), app.getRole(), app.getId());
        }
        if (positionId == null) {
            return Target.none();
        }
        VhPosition position = positionMapper.selectById(positionId);
        if (position == null || !Integer.valueOf(1).equals(position.getStatus())) {
            throw BizException.notFound("岗位不存在或已下架");
        }
        VhCompany company = companyMapper.selectById(position.getCompanyId());
        String label = join(company == null ? null : company.getName(), position.getTitle());
        return new Target(position.getId(), label, position.getTitle(), null);
    }

    private VhResume lockedOwned(Long userId, Long id) {
        VhResume resume = id == null ? null : resumeMapper.lockById(id);
        if (resume == null || !userId.equals(resume.getUserId())) {
            throw BizException.notFound("简历不存在");
        }
        return resume;
    }

    private void assertEditable(Long userId, VhResume resume) {
        if (!quotaService.canEdit(userId, resume)) {
            throw new ResumeAccessException(ResumeAccessException.READONLY,
                "会员已到期，这份简历当前只读；续费后可继续编辑", quotaService.quota(userId));
        }
    }

    private VhResumeVersion requireVersion(Long resumeId, int versionNo) {
        VhResumeVersion version = versionMapper.selectOne(Wrappers.<VhResumeVersion>lambdaQuery()
            .eq(VhResumeVersion::getResumeId, resumeId)
            .eq(VhResumeVersion::getVersionNo, versionNo)
            .last("LIMIT 1"));
        if (version == null) {
            throw BizException.notFound("简历版本不存在");
        }
        return version;
    }

    private ResumeVO toVO(Long userId, VhResume resume) {
        ResumeData data = ResumeJson.parseDataJson(resume.getDataJson());
        ResumeTemplateSnapshot snapshot = ResumeJson.snapshot(resume.getTemplateSnapshot());
        return new ResumeVO(resume.getId(), resume.getTitle(), resume.getTemplateId(), snapshot.getName(),
            resume.getTargetPositionId(), resume.getTargetPositionLabel(), number(resume.getRevision()),
            number(resume.getLastVersionNo()), Integer.valueOf(1).equals(resume.getDraftDirty()),
            quotaService.canEdit(userId, resume), ResumeJson.toApi(resume.getDataJson()),
            ResumeJson.toApi(resume.getPresentationJson()), snapshot, photoUrl(data.getPhoto()),
            quotaService.quota(userId), resume.getCreateTime(), resume.getUpdateTime());
    }

    private ResumeListItemVO toListItem(VhResume resume, boolean editable) {
        ResumeData data = ResumeJson.parseDataJson(resume.getDataJson());
        ResumeTemplateSnapshot snapshot = ResumeJson.snapshot(resume.getTemplateSnapshot());
        return new ResumeListItemVO(resume.getId(), resume.getTitle(), resume.getTemplateId(),
            snapshot.getName(), resume.getTargetPositionId(), resume.getTargetPositionLabel(),
            number(resume.getLastVersionNo()), Integer.valueOf(1).equals(resume.getDraftDirty()), editable,
            resume.getCreateTime(), resume.getUpdateTime(), ResumeJson.toApi(resume.getDataJson()),
            ResumeJson.toApi(resume.getPresentationJson()), snapshot, photoUrl(data.getPhoto()));
    }

    private ResumeVersionVO toVersionVO(VhResumeVersion version) {
        ResumeData data = ResumeJson.parseDataJson(version.getDataJson());
        ResumeTemplateSnapshot snapshot = ResumeJson.snapshot(version.getTemplateSnapshot());
        return new ResumeVersionVO(version.getId(), number(version.getVersionNo()), version.getChangeType(),
            version.getChangeSummary(), version.getSourceVersionNo(), version.getCreateTime(),
            version.getTemplateId(), snapshot.getName(), ResumeJson.toApi(version.getDataJson()),
            ResumeJson.toApi(version.getPresentationJson()), snapshot, photoUrl(data.getPhoto()));
    }

    private boolean photoAvailable(Long userId, String photo) {
        if (photo == null || photo.isBlank()) {
            return true;
        }
        Long fileId = parseId(photo);
        if (fileId == null) {
            return false;
        }
        VhFile file = fileMapper.selectById(fileId);
        return file != null && userId.equals(file.getUploaderId()) && PHOTO_TYPES.contains(file.getType());
    }

    private String photoUrl(String photo) {
        Long fileId = parseId(photo);
        if (fileId == null) {
            return null;
        }
        VhFile file = fileMapper.selectById(fileId);
        return file == null ? null : fileService.renderUrl(file.getObjectKey(), 1);
    }

    private static Long parseId(String value) {
        if (value == null || value.isBlank() || !value.matches("\\d{1,19}")) {
            return null;
        }
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String templateName(String snapshotJson) {
        try {
            return ResumeJson.snapshot(snapshotJson).getName();
        } catch (RuntimeException ex) {
            return "原模板";
        }
    }

    private static String sectionLabel(String section) {
        String key = section == null ? "" : section.trim().toLowerCase(Locale.ROOT);
        return switch (key) {
            case "basic", "profile", "header" -> "基本信息";
            default -> ResumeSections.label(key);
        };
    }

    private static String summaryText(String value, String fallback) {
        String trimmed = value == null ? "" : value.trim();
        return truncate(trimmed.isEmpty() ? fallback : trimmed, 255);
    }

    private static String join(String company, String role) {
        boolean hasCompany = company != null && !company.isBlank();
        boolean hasRole = role != null && !role.isBlank();
        if (hasCompany && hasRole) {
            return company.trim() + "·" + role.trim();
        }
        if (hasCompany) {
            return company.trim();
        }
        return hasRole ? role.trim() : null;
    }

    private static int number(Integer value) {
        return value == null ? 0 : value;
    }

    private static String truncate(String value, int limit) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.codePointCount(0, trimmed.length()) <= limit) {
            return trimmed;
        }
        return trimmed.substring(0, trimmed.offsetByCodePoints(0, limit));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private record Target(Long positionId, String label, String role, Long applicationId) {

        static Target none() {
            return new Target(null, null, null, null);
        }
    }
}
