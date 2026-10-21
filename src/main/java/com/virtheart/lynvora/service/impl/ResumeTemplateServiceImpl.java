package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.resume.ResumeJson;
import com.virtheart.lynvora.core.resume.ResumeTemplateConfig;
import com.virtheart.lynvora.core.resume.ResumeTemplateConfigValidator;
import com.virtheart.lynvora.core.resume.ResumeTemplateSnapshot;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.core.web.Pages;
import com.virtheart.lynvora.entity.VhDict;
import com.virtheart.lynvora.entity.VhFile;
import com.virtheart.lynvora.entity.VhResume;
import com.virtheart.lynvora.entity.VhResumeTemplate;
import com.virtheart.lynvora.entity.dto.ResumeTemplateDTO;
import com.virtheart.lynvora.entity.vo.ResumeTemplateAdminVO;
import com.virtheart.lynvora.entity.vo.ResumeTemplateVO;
import com.virtheart.lynvora.mapper.VhDictMapper;
import com.virtheart.lynvora.mapper.VhFileMapper;
import com.virtheart.lynvora.mapper.VhResumeMapper;
import com.virtheart.lynvora.mapper.VhResumeTemplateMapper;
import com.virtheart.lynvora.service.MembershipService;
import com.virtheart.lynvora.service.ResumeTemplateService;
import com.virtheart.lynvora.service.VhFileService;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class ResumeTemplateServiceImpl
    extends MPJBaseServiceImpl<VhResumeTemplateMapper, VhResumeTemplate>
    implements ResumeTemplateService {

    private static final String CATEGORY_TYPE = "resume_template_category";
    private static final String FREE = "free";
    private static final String MEMBER = "member";
    private static final int DRAFT = 0;
    private static final int PUBLISHED = 1;
    private static final int OFFLINE = 2;

    private final VhDictMapper dictMapper;
    private final VhFileMapper fileMapper;
    private final VhResumeMapper resumeMapper;
    private final VhFileService fileService;
    private final MembershipService membershipService;

    @Override
    public List<ResumeTemplateVO> listPublished(Long userId) {
        List<VhResumeTemplate> rows = list(Wrappers.<VhResumeTemplate>lambdaQuery()
            .eq(VhResumeTemplate::getStatus, PUBLISHED)
            .orderByDesc(VhResumeTemplate::getRecommended)
            .orderByAsc(VhResumeTemplate::getSort)
            .orderByAsc(VhResumeTemplate::getId));
        Map<String, String> categories = categoryNames();
        boolean member = membershipService.isActive(userId);
        return rows.stream().map(row -> toUserVO(row, categories, member)).toList();
    }

    @Override
    public ResumeTemplateVO published(Long userId, Long templateId) {
        VhResumeTemplate row = getById(templateId);
        if (row == null || !Integer.valueOf(PUBLISHED).equals(row.getStatus())) {
            throw BizException.notFound("模板不存在或已下架");
        }
        return toUserVO(row, categoryNames(), membershipService.isActive(userId));
    }

    @Override
    public VhResumeTemplate requirePublished(Long templateId) {
        VhResumeTemplate row = templateId == null ? null : getById(templateId);
        if (row == null || !Integer.valueOf(PUBLISHED).equals(row.getStatus())) {
            throw BizException.notFound("模板不存在或已下架");
        }
        return row;
    }

    @Override
    public ResumeTemplateSnapshot snapshot(VhResumeTemplate template) {
        ResumeTemplateSnapshot snapshot = new ResumeTemplateSnapshot();
        snapshot.setTemplateId(template.getId());
        snapshot.setCode(template.getCode());
        snapshot.setName(template.getName());
        snapshot.setVersion(template.getVersion() == null ? 1 : template.getVersion());
        snapshot.setConfig(ResumeJson.parseConfigJson(template.getConfigJson()));
        return snapshot;
    }

    @Override
    public PageResult<ResumeTemplateAdminVO> page(String keyword, String categoryCode, String tier,
                                                  Integer status, long pageNum, long pageSize) {
        var wrapper = Wrappers.<VhResumeTemplate>lambdaQuery().orderByAsc(VhResumeTemplate::getSort)
            .orderByDesc(VhResumeTemplate::getId);
        String kw = keyword == null ? "" : keyword.trim();
        if (!kw.isEmpty()) {
            wrapper.and(inner -> inner.like(VhResumeTemplate::getName, kw)
                .or().like(VhResumeTemplate::getCode, kw));
        }
        if (categoryCode != null && !categoryCode.isBlank()) {
            wrapper.eq(VhResumeTemplate::getCategoryCode, categoryCode.trim());
        }
        if (tier != null && !tier.isBlank()) {
            wrapper.eq(VhResumeTemplate::getTier, tier.trim());
        }
        if (status != null) {
            wrapper.eq(VhResumeTemplate::getStatus, status);
        }
        Page<VhResumeTemplate> page = page(new Page<>(Pages.pageNum(pageNum), Pages.pageSize(pageSize)), wrapper);
        Map<String, String> categories = categoryNames();
        Map<Long, Long> usage = usageCounts(page.getRecords().stream().map(VhResumeTemplate::getId).toList());
        List<ResumeTemplateAdminVO> rows = page.getRecords().stream()
            .map(row -> toAdminVO(row, categories, usage.getOrDefault(row.getId(), 0L)))
            .toList();
        return PageResult.of(page, rows);
    }

    @Override
    public ResumeTemplateAdminVO detail(Long id) {
        VhResumeTemplate row = require(id);
        return toAdminVO(row, categoryNames(), usageCounts(List.of(id)).getOrDefault(id, 0L));
    }

    @Override
    @Transactional
    public ResumeTemplateAdminVO create(ResumeTemplateDTO dto) {
        validateMeta(dto);
        String code = dto.code().trim().toLowerCase(Locale.ROOT);
        Long exists = baseMapper.selectCount(Wrappers.<VhResumeTemplate>lambdaQuery()
            .eq(VhResumeTemplate::getCode, code));
        if (exists != null && exists > 0) {
            throw BizException.conflict("模板编码已被占用");
        }
        ResumeTemplateConfig config = ResumeJson.parseConfig(dto.config());
        ResumeTemplateConfigValidator.validate(config, false);
        validateCover(dto.coverFileId());

        VhResumeTemplate row = new VhResumeTemplate();
        row.setCode(code);
        row.setName(dto.name().trim());
        row.setCategoryCode(dto.categoryCode().trim());
        row.setDescription(blankToNull(dto.description()));
        row.setCoverFileId(dto.coverFileId());
        row.setConfigJson(ResumeJson.write(config));
        row.setTier(dto.tier().trim());
        row.setStatus(DRAFT);
        row.setRecommended(Integer.valueOf(1).equals(dto.recommended()) ? 1 : 0);
        row.setSort(dto.sort() == null ? 0 : dto.sort());
        // 草稿还没有线上版本；首次发布时 +1 变成 v1
        row.setVersion(0);
        save(row);
        return toAdminVO(row, categoryNames(), 0);
    }

    @Override
    @Transactional
    public ResumeTemplateAdminVO update(Long id, ResumeTemplateDTO dto) {
        VhResumeTemplate row = require(id);
        validateMeta(dto);
        String code = dto.code().trim().toLowerCase(Locale.ROOT);
        if (!row.getCode().equals(code)) {
            throw new BizException("模板编码创建后不可修改");
        }
        ResumeTemplateConfig config = ResumeJson.parseConfig(dto.config());
        ResumeTemplateConfigValidator.validate(config, false);
        validateCover(dto.coverFileId());

        update(Wrappers.<VhResumeTemplate>lambdaUpdate()
            .eq(VhResumeTemplate::getId, id)
            .set(VhResumeTemplate::getName, dto.name().trim())
            .set(VhResumeTemplate::getCategoryCode, dto.categoryCode().trim())
            .set(VhResumeTemplate::getDescription, blankToNull(dto.description()))
            .set(VhResumeTemplate::getCoverFileId, dto.coverFileId())
            .set(VhResumeTemplate::getTier, dto.tier().trim())
            .set(VhResumeTemplate::getRecommended, Integer.valueOf(1).equals(dto.recommended()) ? 1 : 0)
            .set(VhResumeTemplate::getSort, dto.sort() == null ? 0 : dto.sort())
            // 已发布模板的编辑落在草稿列，线上配置等发布时再覆盖
            .set(VhResumeTemplate::getDraftConfigJson, ResumeJson.write(config)));
        return detail(id);
    }

    @Override
    @Transactional
    public ResumeTemplateAdminVO publish(Long id) {
        VhResumeTemplate row = require(id);
        if (Integer.valueOf(PUBLISHED).equals(row.getStatus()) && row.getDraftConfigJson() == null) {
            throw BizException.conflict("模板已发布且没有新修改");
        }
        String effective = row.getDraftConfigJson() == null ? row.getConfigJson() : row.getDraftConfigJson();
        ResumeTemplateConfig config = ResumeJson.parseConfigJson(effective);
        ResumeTemplateConfigValidator.validate(config, true);
        validateCategory(row.getCategoryCode());
        validateCover(row.getCoverFileId());

        int version = row.getVersion() == null ? 0 : row.getVersion();
        update(Wrappers.<VhResumeTemplate>lambdaUpdate()
            .eq(VhResumeTemplate::getId, id)
            .set(VhResumeTemplate::getConfigJson, effective)
            .set(VhResumeTemplate::getDraftConfigJson, null)
            .set(VhResumeTemplate::getVersion, version + 1)
            .set(VhResumeTemplate::getStatus, PUBLISHED));
        return detail(id);
    }

    @Override
    public ResumeTemplateAdminVO offline(Long id) {
        VhResumeTemplate row = require(id);
        if (!Integer.valueOf(PUBLISHED).equals(row.getStatus())) {
            throw BizException.conflict("只有已发布的模板可以下架");
        }
        update(Wrappers.<VhResumeTemplate>lambdaUpdate()
            .eq(VhResumeTemplate::getId, id)
            .set(VhResumeTemplate::getStatus, OFFLINE));
        return detail(id);
    }

    @Override
    @Transactional
    public ResumeTemplateAdminVO duplicate(Long id) {
        VhResumeTemplate row = require(id);
        String effective = row.getDraftConfigJson() == null ? row.getConfigJson() : row.getDraftConfigJson();
        VhResumeTemplate copy = new VhResumeTemplate();
        copy.setCode(uniqueCopyCode(row.getCode()));
        copy.setName(truncate(row.getName() + "（副本）", 64));
        copy.setCategoryCode(row.getCategoryCode());
        copy.setDescription(row.getDescription());
        copy.setCoverFileId(row.getCoverFileId());
        copy.setConfigJson(effective);
        copy.setTier(row.getTier());
        copy.setStatus(DRAFT);
        copy.setRecommended(0);
        copy.setSort(row.getSort());
        copy.setVersion(0);
        save(copy);
        return toAdminVO(copy, categoryNames(), 0);
    }

    @Override
    public void remove(Long id) {
        require(id);
        // 逻辑删除：已有简历仍用自己的模板快照渲染，不读这张表
        removeById(id);
    }

    private VhResumeTemplate require(Long id) {
        VhResumeTemplate row = id == null ? null : getById(id);
        if (row == null) {
            throw BizException.notFound("模板不存在");
        }
        return row;
    }

    private void validateMeta(ResumeTemplateDTO dto) {
        if (!FREE.equals(dto.tier().trim()) && !MEMBER.equals(dto.tier().trim())) {
            throw new BizException("模板等级只能是 free / member");
        }
        validateCategory(dto.categoryCode().trim());
    }

    private void validateCategory(String code) {
        Long known = dictMapper.selectCount(Wrappers.<VhDict>lambdaQuery()
            .eq(VhDict::getType, CATEGORY_TYPE)
            .eq(VhDict::getCode, code)
            .eq(VhDict::getStatus, 1));
        if (known == null || known == 0) {
            throw new BizException("模板分类不存在或已停用");
        }
    }

    private void validateCover(Long coverFileId) {
        if (coverFileId == null) {
            return;
        }
        VhFile file = fileMapper.selectById(coverFileId);
        if (file == null) {
            throw BizException.notFound("封面文件不存在");
        }
        if (file.getType() == null || !file.getType().startsWith("image/")) {
            throw new BizException("封面只能是图片");
        }
    }

    private ResumeTemplateVO toUserVO(VhResumeTemplate row, Map<String, String> categories, boolean member) {
        // 用户端只认已发布配置；后台编辑中的草稿不能提前泄露到模板库
        ResumeTemplateConfig config = ResumeJson.parseConfigJson(row.getConfigJson());
        boolean usable = FREE.equals(row.getTier()) || member;
        return new ResumeTemplateVO(row.getId(), row.getCode(), row.getName(), row.getCategoryCode(),
            categories.get(row.getCategoryCode()), row.getDescription(), row.getTier(),
            Integer.valueOf(1).equals(row.getRecommended()), row.getSort() == null ? 0 : row.getSort(),
            coverUrl(row.getCoverFileId()), config, usable);
    }

    private ResumeTemplateAdminVO toAdminVO(VhResumeTemplate row, Map<String, String> categories, long usage) {
        String effective = row.getDraftConfigJson() == null ? row.getConfigJson() : row.getDraftConfigJson();
        return new ResumeTemplateAdminVO(row.getId(), row.getCode(), row.getName(), row.getCategoryCode(),
            categories.get(row.getCategoryCode()), row.getDescription(), row.getCoverFileId(),
            coverUrl(row.getCoverFileId()), ResumeJson.parseConfigJson(effective),
            row.getDraftConfigJson() != null, row.getTier(), row.getStatus(),
            Integer.valueOf(1).equals(row.getRecommended()), row.getSort() == null ? 0 : row.getSort(),
            row.getVersion() == null ? 0 : row.getVersion(), usage, row.getCreateTime(), row.getUpdateTime());
    }

    private Map<String, String> categoryNames() {
        Map<String, String> names = new HashMap<>();
        for (VhDict dict : dictMapper.selectList(Wrappers.<VhDict>lambdaQuery()
            .eq(VhDict::getType, CATEGORY_TYPE)
            .orderByAsc(VhDict::getSort))) {
            names.put(dict.getCode(), dict.getName());
        }
        return names;
    }

    private Map<Long, Long> usageCounts(List<Long> templateIds) {
        if (templateIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, Long> counts = new HashMap<>();
        for (Map<String, Object> row : resumeMapper.countByTemplateIds(templateIds)) {
            Object templateId = row.get("templateId");
            Object cnt = row.get("cnt");
            if (templateId instanceof Number id && cnt instanceof Number value) {
                counts.put(id.longValue(), value.longValue());
            }
        }
        return counts;
    }

    private String coverUrl(Long fileId) {
        if (fileId == null) {
            return null;
        }
        VhFile file = fileMapper.selectById(fileId);
        return file == null ? null : fileService.renderUrl(file.getObjectKey(), 1);
    }

    private String uniqueCopyCode(String code) {
        for (int i = 0; i < 5; i++) {
            String candidate = truncate(code + "-copy-" + UUID.randomUUID().toString().substring(0, 4), 64);
            Long exists = baseMapper.selectCount(Wrappers.<VhResumeTemplate>lambdaQuery()
                .eq(VhResumeTemplate::getCode, candidate));
            if (exists == null || exists == 0) {
                return candidate;
            }
        }
        throw new BizException(409, "复制失败，请重试");
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String truncate(String value, int limit) {
        return value.length() <= limit ? value : value.substring(0, limit);
    }
}
