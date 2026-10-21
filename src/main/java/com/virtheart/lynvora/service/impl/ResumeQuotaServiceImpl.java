package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.virtheart.lynvora.core.exception.ResumeAccessException;
import com.virtheart.lynvora.entity.VhResume;
import com.virtheart.lynvora.entity.VhResumeTemplate;
import com.virtheart.lynvora.entity.VhResumeVersion;
import com.virtheart.lynvora.entity.vo.ResumeQuotaVO;
import com.virtheart.lynvora.mapper.VhResumeMapper;
import com.virtheart.lynvora.mapper.VhResumeVersionMapper;
import com.virtheart.lynvora.mapper.VhUserMapper;
import com.virtheart.lynvora.service.MembershipService;
import com.virtheart.lynvora.service.ResumeQuotaService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ResumeQuotaServiceImpl implements ResumeQuotaService {

    public static final int FREE_RESUME_LIMIT = 1;
    public static final int MEMBER_RESUME_LIMIT = 20;
    public static final int FREE_VERSION_LIMIT = 3;

    private final VhResumeMapper resumeMapper;
    private final VhResumeVersionMapper versionMapper;
    private final VhUserMapper userMapper;
    private final MembershipService membershipService;

    @Override
    @Transactional
    public void assertCanCreate(Long userId) {
        // 先锁用户行，后面所有读都在锁之后：并发的两个新建请求不能同时看到「还没到上限」
        userMapper.lockById(userId);
        boolean member = membershipService.isActive(userId);
        int limit = member ? MEMBER_RESUME_LIMIT : FREE_RESUME_LIMIT;
        long used = resumeMapper.lockIdsByUser(userId).size();
        if (used >= limit) {
            throw new ResumeAccessException(ResumeAccessException.QUOTA,
                member ? "会员最多保存 " + MEMBER_RESUME_LIMIT + " 份简历，删除后可再建"
                    : "免费版最多保存 1 份简历，开通会员可保存 " + MEMBER_RESUME_LIMIT + " 份",
                quota(userId));
        }
    }

    @Override
    public void assertCanAddVersion(Long userId, VhResume resume) {
        if (membershipService.isActive(userId)) {
            return;
        }
        long used = versionMapper.lockIdsByResume(resume.getId()).size();
        if (used >= FREE_VERSION_LIMIT) {
            throw new ResumeAccessException(ResumeAccessException.VERSION_QUOTA,
                "免费版每份简历最多保存 " + FREE_VERSION_LIMIT + " 个版本，开通会员后不限",
                quota(userId));
        }
    }

    @Override
    public void assertCanUseTemplate(Long userId, VhResumeTemplate template) {
        if ("free".equals(template.getTier()) || membershipService.isActive(userId)) {
            return;
        }
        throw new ResumeAccessException(ResumeAccessException.TEMPLATE_MEMBER_ONLY,
            "这套模板仅会员可用，开通后可使用全部模板", quota(userId));
    }

    @Override
    public void assertCanUseAiWrite(Long userId) {
        if (membershipService.isActive(userId)) {
            return;
        }
        throw new ResumeAccessException(ResumeAccessException.AI_MEMBER_ONLY,
            "AI 生成与改写仅会员可用，开通后可让 AI 直接写入简历", quota(userId));
    }

    @Override
    public boolean canEdit(Long userId, VhResume resume) {
        if (membershipService.isActive(userId)) {
            return true;
        }
        VhResume latest = resumeMapper.selectOne(Wrappers.<VhResume>lambdaQuery()
            .eq(VhResume::getUserId, userId)
            .orderByDesc(VhResume::getUpdateTime)
            .orderByDesc(VhResume::getId)
            .last("LIMIT 1"));
        return latest != null && latest.getId().equals(resume.getId());
    }

    @Override
    public ResumeQuotaVO quota(Long userId) {
        boolean member = membershipService.isActive(userId);
        long used = resumeMapper.selectCount(Wrappers.<VhResume>lambdaQuery()
            .eq(VhResume::getUserId, userId));
        return new ResumeQuotaVO(member, member ? MEMBER_RESUME_LIMIT : FREE_RESUME_LIMIT, used,
            member ? null : FREE_VERSION_LIMIT);
    }
}
