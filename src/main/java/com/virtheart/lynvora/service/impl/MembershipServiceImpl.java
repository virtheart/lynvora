package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.entity.VhMembership;
import com.virtheart.lynvora.entity.VhPlan;
import com.virtheart.lynvora.entity.vo.MembershipVO;
import com.virtheart.lynvora.mapper.VhMembershipMapper;
import com.virtheart.lynvora.mapper.VhPlanMapper;
import com.virtheart.lynvora.service.ConfigService;
import com.virtheart.lynvora.service.MembershipService;
import com.virtheart.lynvora.service.NotificationService;
import java.util.Calendar;
import java.util.Date;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MembershipServiceImpl extends MPJBaseServiceImpl<VhMembershipMapper, VhMembership>
    implements MembershipService {

    /** 注册赠送开关：与额度赠送各自独立 */
    private static final String CFG_GIFT_ENABLED = "gift.membership_enabled";

    /** 注册赠送时长，单位由 CFG_GIFT_UNIT 决定 */
    private static final String CFG_GIFT_DURATION = "gift.membership_duration";
    private static final String CFG_GIFT_UNIT = "gift.membership_unit";

    private final VhPlanMapper planMapper;
    private final NotificationService notificationService;
    private final ConfigService configService;

    @Override
    public MembershipVO current(Long userId) {
        VhMembership membership = findOf(userId);
        if (membership == null) {
            return null;
        }
        VhPlan plan = membership.getPlanId() == null ? null
            : planMapper.selectById(membership.getPlanId());
        return toVO(membership, plan, new Date());
    }

    @Override
    public boolean isActive(Long userId) {
        VhMembership membership = findOf(userId);
        return membership != null && membership.getStatus() != null && membership.getStatus() == 1
            && membership.getEndTime() != null && membership.getEndTime().after(new Date());
    }

    @Override
    @Transactional
    public MembershipVO subscribe(Long userId, Long planId, Boolean renewRemind) {
        return extend(userId, requirePlan(planId), renewRemind, null);
    }

    @Override
    @Transactional
    public MembershipVO grant(Long userId, Long planId, String orderNo) {
        return extend(userId, requirePlan(planId), null, orderNo);
    }

    @Override
    public void grantRegistrationGift(Long userId) {
        if (!configService.getBool(CFG_GIFT_ENABLED, false)) {
            return;
        }
        int amount = configService.getInt(CFG_GIFT_DURATION, 0);
        if (amount <= 0) {
            return;
        }
        int unit = "hour".equalsIgnoreCase(configService.get(CFG_GIFT_UNIT, "day"))
            ? Calendar.HOUR_OF_DAY : Calendar.DAY_OF_MONTH;
        Date now = new Date();
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(now);
        calendar.add(unit, amount);

        VhMembership gift = new VhMembership();
        gift.setUserId(userId);
        gift.setStartTime(now);
        gift.setEndTime(calendar.getTime());
        gift.setStatus(1);
        gift.setRenewRemind(0);
        try {
            save(gift);
        } catch (DuplicateKeyException ignored) {
            // uk_vh_membership_user：同一账号只可能注册一次，并发重放时认第一条
        }
    }

    private VhPlan requirePlan(Long planId) {
        VhPlan plan = planMapper.selectById(planId);
        if (plan == null || plan.getStatus() == null || plan.getStatus() != 1) {
            throw BizException.notFound("套餐不存在或已下架");
        }
        return plan;
    }

    /**
     * @param renewRemind null 表示保留用户已有选择（赠送、后台线下开通），新开通默认关闭
     * @param giftOrderNo 非空表示赠送，通知文案与去重键都按赠送走
     */
    private MembershipVO extend(Long userId, VhPlan plan, Boolean renewRemind, String giftOrderNo) {
        boolean gift = giftOrderNo != null;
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
            created.setPlanId(plan.getId());
            created.setStartTime(now);
            created.setEndTime(end);
            created.setStatus(1);
            created.setRenewRemind(Boolean.TRUE.equals(renewRemind) ? 1 : 0);
            save(created);
            notifySubscribed(userId, plan, now, end, giftOrderNo);
            return toVO(created, plan, now);
        }

        var patch = Wrappers.<VhMembership>lambdaUpdate()
            .eq(VhMembership::getId, existing.getId())
            .set(VhMembership::getPlanId, plan.getId())
            .set(VhMembership::getStartTime, stillValid ? existing.getStartTime() : now)
            .set(VhMembership::getEndTime, end)
            .set(VhMembership::getStatus, 1);
        if (renewRemind != null) {
            patch.set(VhMembership::getRenewRemind, renewRemind ? 1 : 0);
        }
        update(patch);
        notifySubscribed(userId, plan, stillValid ? existing.getStartTime() : now, end, giftOrderNo);
        return toVO(getById(existing.getId()), plan, now);
    }

    /**
     * 订阅成功给本人留一条站内信。
     *
     * <p>bizKey 用「本次会员期的开始时间」拼：同一段有效期里重复开通（支付回调重放、
     * 用户连点两次）只确认一次；会员过期后再开通是一段新的有效期，照常通知。
     * 用到期日做键是错的——续订必然改变到期日，去重就失效了。
     */
    private void notifySubscribed(Long userId, VhPlan plan, Date startTime, Date endTime,
                                  String giftOrderNo) {
        String from = new java.text.SimpleDateFormat("yyyy-MM-dd").format(startTime);
        String deadline = new java.text.SimpleDateFormat("yyyy-MM-dd").format(endTime);
        boolean gift = giftOrderNo != null;
        notificationService.push(userId, "membership", gift ? "会员已赠送" : "会员已开通",
            (gift ? "平台赠送的 " : "") + plan.getName() + " 已生效，有效期至 " + deadline + "。",
            "/benefits", gift ? "membership:gift:" + giftOrderNo
                : "membership:" + plan.getId() + ":" + from);
    }

    @Override
    public void setRenewRemind(Long userId, boolean enabled) {
        VhMembership membership = findOf(userId);
        if (membership == null) {
            throw BizException.notFound("还没有开通会员");
        }
        update(Wrappers.<VhMembership>lambdaUpdate()
            .eq(VhMembership::getId, membership.getId())
            .set(VhMembership::getRenewRemind, enabled ? 1 : 0));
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
            membership.getStartTime(), membership.getEndTime(), active,
            Integer.valueOf(1).equals(membership.getRenewRemind()));
    }

    private static Date plusMonths(Date base, int months) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(base);
        calendar.add(Calendar.MONTH, months);
        return calendar.getTime();
    }
}
