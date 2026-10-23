package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.entity.VhApplication;
import com.virtheart.lynvora.entity.VhApplicationEvent;
import com.virtheart.lynvora.entity.VhCompany;
import com.virtheart.lynvora.entity.VhPosition;
import com.virtheart.lynvora.entity.VhResume;
import com.virtheart.lynvora.entity.dto.ApplicationEventDTO;
import com.virtheart.lynvora.entity.vo.ApplicationBriefVO;
import com.virtheart.lynvora.entity.vo.ApplicationEventVO;
import com.virtheart.lynvora.entity.vo.ApplicationVO;
import com.virtheart.lynvora.mapper.VhApplicationEventMapper;
import com.virtheart.lynvora.mapper.VhApplicationMapper;
import com.virtheart.lynvora.mapper.VhCompanyMapper;
import com.virtheart.lynvora.mapper.VhPositionMapper;
import com.virtheart.lynvora.mapper.VhResumeMapper;
import com.virtheart.lynvora.service.ApplicationService;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ApplicationServiceImpl extends MPJBaseServiceImpl<VhApplicationMapper, VhApplication>
    implements ApplicationService {

    /** 免费版最多记这么多条；会员不限（与套餐里「进展不限条数」一致） */
    private static final int FREE_APPLICATION_LIMIT = 10;

    private static final Set<String> STAGES =
        Set.of("applied", "assessment", "interview", "intent", "offer", "closed");

    private final VhApplicationEventMapper eventMapper;
    private final VhPositionMapper positionMapper;
    private final VhCompanyMapper companyMapper;
    private final VhResumeMapper resumeMapper;

    @Override
    public List<ApplicationVO> mine(Long userId) {
        List<VhApplication> apps = list(Wrappers.<VhApplication>lambdaQuery()
            .eq(VhApplication::getUserId, userId)
            .orderByDesc(VhApplication::getCreateTime)
            .orderByDesc(VhApplication::getId));
        if (apps.isEmpty()) {
            return List.of();
        }
        Map<Long, List<ApplicationEventVO>> events = eventsOf(
            apps.stream().map(VhApplication::getId).toList());
        Set<Long> alive = aliveResumeIds(apps);
        return apps.stream()
            .map(app -> ApplicationVO.of(app, events.getOrDefault(app.getId(), List.of()),
                app.getResumeId() != null && alive.contains(app.getResumeId())))
            .toList();
    }

    @Override
    @Transactional
    public ApplicationVO create(Long userId, Long positionId, boolean member) {
        long owned = count(Wrappers.<VhApplication>lambdaQuery().eq(VhApplication::getUserId, userId));
        if (!member && owned >= FREE_APPLICATION_LIMIT) {
            throw new BizException(403,
                "免费版最多记录 " + FREE_APPLICATION_LIMIT + " 条投递，开通会员后不限条数");
        }

        VhPosition position = positionMapper.selectById(positionId);
        if (position == null || !Integer.valueOf(1).equals(position.getStatus())) {
            throw BizException.notFound("岗位不存在或已下架");
        }
        VhApplication existing = getOne(Wrappers.<VhApplication>lambdaQuery()
            .eq(VhApplication::getUserId, userId)
            .eq(VhApplication::getPositionId, positionId), false);
        if (existing != null) {
            throw new BizException(409, "这条岗位已经记过投递了");
        }

        VhCompany company = companyMapper.selectById(position.getCompanyId());

        VhApplication app = new VhApplication();
        app.setUserId(userId);
        app.setPositionId(positionId);
        app.setCompany(company == null ? "未知公司" : company.getName());
        app.setRole(position.getTitle());
        app.setCategory(company == null ? null : company.getIndustryCode());
        app.setCity(position.getCityCode());
        app.setAnnouncementUrl(position.getSourceUrl());
        app.setApplyUrl(position.getApplyUrl());
        save(app);

        VhApplicationEvent first = new VhApplicationEvent();
        first.setApplicationId(app.getId());
        first.setStage("applied");
        first.setHappenedOn(LocalDate.now());
        first.setNote("从岗位库记录");
        eventMapper.insert(first);

        return ApplicationVO.of(app, List.of(ApplicationEventVO.of(first)), false);
    }

    @Override
    public ApplicationVO addEvent(Long userId, Long applicationId, ApplicationEventDTO dto) {
        VhApplication app = requireOwned(userId, applicationId);
        String stage = dto.stage() == null ? "" : dto.stage().trim();
        if (!STAGES.contains(stage)) {
            throw new BizException("未知的阶段：" + stage);
        }

        VhApplicationEvent event = new VhApplicationEvent();
        event.setApplicationId(app.getId());
        event.setStage(stage);
        event.setStep(blankToNull(dto.step()));
        event.setHappenedOn(dto.at() == null ? LocalDate.now() : dto.at());
        event.setNote(blankToNull(dto.note()));
        eventMapper.insert(event);

        return ApplicationVO.of(app, eventsOf(List.of(app.getId())).getOrDefault(app.getId(), List.of()),
            resumeAvailable(app));
    }

    @Override
    @Transactional
    public ApplicationVO bindResume(Long userId, Long applicationId, Long resumeId, Long resumeVersionId,
                                    String resumeTitle) {
        VhApplication app = requireOwned(userId, applicationId);
        // 一个岗位只认一份简历：已关联且简历还在时，只允许更新版本快照，不允许换成另一份。
        // 原简历被删后 selectById 返回 null，此时允许重新关联，否则这条投递会永远卡死。
        if (app.getResumeId() != null && !app.getResumeId().equals(resumeId)
            && resumeMapper.selectById(app.getResumeId()) != null) {
            throw new BizException(409, "这条投递已关联" + resumeLabel(app)
                + "，只能继续修改这份简历；如需更换，请先在「我的简历」中删除原简历。");
        }
        update(Wrappers.<VhApplication>lambdaUpdate()
            .eq(VhApplication::getId, app.getId())
            .set(VhApplication::getResumeId, resumeId)
            .set(VhApplication::getResumeVersionId, resumeVersionId)
            .set(VhApplication::getResumeTitle, truncate(resumeTitle, 80)));
        app.setResumeId(resumeId);
        app.setResumeVersionId(resumeVersionId);
        app.setResumeTitle(truncate(resumeTitle, 80));
        return ApplicationVO.of(app, eventsOf(List.of(app.getId())).getOrDefault(app.getId(), List.of()), true);
    }

    @Override
    @Transactional
    public void remove(Long userId, Long applicationId) {
        requireOwned(userId, applicationId);
        // 硬删：软删会继续占着 (user_id, position_id) 唯一键，用户删掉后想重记就会被 1062 挡住
        eventMapper.delete(Wrappers.<VhApplicationEvent>lambdaQuery()
            .eq(VhApplicationEvent::getApplicationId, applicationId));
        removeById(applicationId);
    }

    @Override
    public ApplicationBriefVO brief(Long userId, Long positionId) {
        VhApplication app = getOne(Wrappers.<VhApplication>lambdaQuery()
            .eq(VhApplication::getUserId, userId)
            .eq(VhApplication::getPositionId, positionId), false);
        if (app == null) {
            return null;
        }
        VhApplicationEvent latest = eventMapper.selectOne(Wrappers.<VhApplicationEvent>lambdaQuery()
            .eq(VhApplicationEvent::getApplicationId, app.getId())
            .orderByDesc(VhApplicationEvent::getHappenedOn)
            .orderByDesc(VhApplicationEvent::getId)
            .last("LIMIT 1"));
        return new ApplicationBriefVO(app.getId(), latest == null ? "applied" : latest.getStage());
    }

    /** 一次查完这些投递的全部事件，按日期正序——时间线是从上往下读的 */
    private Map<Long, List<ApplicationEventVO>> eventsOf(List<Long> applicationIds) {
        if (applicationIds.isEmpty()) {
            return Map.of();
        }
        List<VhApplicationEvent> events = eventMapper.selectList(Wrappers.<VhApplicationEvent>lambdaQuery()
            .in(VhApplicationEvent::getApplicationId, applicationIds)
            .orderByAsc(VhApplicationEvent::getHappenedOn)
            .orderByAsc(VhApplicationEvent::getId));

        Map<Long, List<ApplicationEventVO>> grouped = new HashMap<>();
        for (VhApplicationEvent event : events) {
            grouped.computeIfAbsent(event.getApplicationId(), key -> new ArrayList<>())
                .add(ApplicationEventVO.of(event));
        }
        return grouped;
    }

    @Override
    public VhApplication requireOwned(Long userId, Long applicationId) {
        VhApplication app = getById(applicationId);
        if (app == null) {
            throw BizException.notFound("投递记录不存在");
        }
        if (!userId.equals(app.getUserId())) {
            // 不区分「不存在」和「不是你的」会让探测变得容易，但这里两者都没有信息价值，直接 404
            throw BizException.notFound("投递记录不存在");
        }
        return app;
    }

    /** 一次查完这批投递关联的简历是否还在，不给每条记录各补一次查询。 */
    private Set<Long> aliveResumeIds(List<VhApplication> apps) {
        Set<Long> linked = apps.stream()
            .map(VhApplication::getResumeId)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
        if (linked.isEmpty()) {
            return Set.of();
        }
        Set<Long> alive = new HashSet<>();
        for (VhResume resume : resumeMapper.selectList(Wrappers.<VhResume>lambdaQuery()
            .select(VhResume::getId)
            .in(VhResume::getId, linked))) {
            alive.add(resume.getId());
        }
        return alive;
    }

    private boolean resumeAvailable(VhApplication app) {
        return app.getResumeId() != null && resumeMapper.selectById(app.getResumeId()) != null;
    }

    private static String resumeLabel(VhApplication app) {
        String title = app.getResumeTitle();
        return title == null || title.isBlank() ? "简历 #" + app.getResumeId() : "《" + title + "》";
    }

    private static String truncate(String value, int limit) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.codePointCount(0, trimmed.length()) <= limit) {
            return trimmed;
        }
        return trimmed.substring(0, trimmed.offsetByCodePoints(0, limit));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
