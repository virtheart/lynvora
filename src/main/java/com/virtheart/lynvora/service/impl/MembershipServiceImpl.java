package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.entity.VhMembership;
import com.virtheart.lynvora.entity.VhPlan;
import com.virtheart.lynvora.entity.vo.MembershipVO;
import com.virtheart.lynvora.mapper.VhMembershipMapper;
import com.virtheart.lynvora.mapper.VhPlanMapper;
import com.virtheart.lynvora.service.MembershipService;
import java.util.Calendar;
import java.util.Date;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MembershipServiceImpl extends MPJBaseServiceImpl<VhMembershipMapper, VhMembership>
    implements MembershipService {

    private final VhPlanMapper planMapper;

    @Override
    public MembershipVO current(Long userId) {
        VhMembership membership = findOf(userId);
        if (membership == null) {
            return null;
        }
        return toVO(membership, planMapper.selectById(membership.getPlanId()), new Date());
    }

    @Override
    @Transactional
    public MembershipVO subscribe(Long userId, Long planId) {
        VhPlan plan = planMapper.selectById(planId);
        if (plan == null || plan.getStatus() == null || plan.getStatus() != 1) {
            throw BizException.notFound("套餐不存在或已下架");
        }
        Date now = new Date();
        VhMembership existing = findOf(userId);
        // 还在有效期内就从原到期时间顺延，不吞掉用户已经付过的剩余天数
        boolean stillValid = existing != null && existing.getStatus() != null && existing.getStatus() == 1
            && existing.getEndTime() != null && existing.getEndTime().after(now);
        Date base = stillValid ? existing.getEndTime() : now;
        Date end = plusMonths(base, plan.getPeriodMonths());

        if (existing == null) {
            VhMembership created = new VhMembership();
            created.setUserId(userId);
            created.setPlanId(planId);
            created.setStartTime(now);
            created.setEndTime(end);
            created.setStatus(1);
            save(created);
            return toVO(created, plan, now);
        }

        update(Wrappers.<VhMembership>lambdaUpdate()
            .eq(VhMembership::getId, existing.getId())
            .set(VhMembership::getPlanId, planId)
            .set(VhMembership::getStartTime, stillValid ? existing.getStartTime() : now)
            .set(VhMembership::getEndTime, end)
            .set(VhMembership::getStatus, 1));
        return toVO(getById(existing.getId()), plan, now);
    }

    private VhMembership findOf(Long userId) {
        return getOne(Wrappers.<VhMembership>lambdaQuery().eq(VhMembership::getUserId, userId), false);
    }

    private static MembershipVO toVO(VhMembership membership, VhPlan plan, Date now) {
        boolean active = membership.getStatus() != null && membership.getStatus() == 1
            && membership.getEndTime() != null && membership.getEndTime().after(now);
        return new MembershipVO(membership.getId(), membership.getPlanId(),
            plan == null ? null : plan.getCode(),
            plan == null ? null : plan.getName(),
            membership.getStartTime(), membership.getEndTime(), active);
    }

    private static Date plusMonths(Date base, int months) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(base);
        calendar.add(Calendar.MONTH, months);
        return calendar.getTime();
    }
}
