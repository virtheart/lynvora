package com.virtheart.lynvora.service;

import com.github.yulichang.base.MPJBaseService;
import com.virtheart.lynvora.entity.VhMembership;
import com.virtheart.lynvora.entity.vo.MembershipVO;

public interface MembershipService extends MPJBaseService<VhMembership> {

    /** 我的会员；没买过返回 null，前端按未开通展示 */
    MembershipVO current(Long userId);

    /** 当前是否有有效会员；简历额度与 AI 写入用它，避免各控制器各写一遍有效期判断。 */
    boolean isActive(Long userId);

    /**
     * 订阅/开通会员。
     *
     * @param renewRemind 是否接收到期提醒：站内信始终发，邮件/短信仅在已绑定邮箱/手机号时发；不会自动扣款。
     *                    null = 保持用户现有选择（后台线下开通），新开通默认关闭
     */
    MembershipVO subscribe(Long userId, Long planId, Boolean renewRemind);

    /**
     * 平台赠送会员：有效期同样从现有到期时间顺延。
     *
     * <p>与 {@link #subscribe} 的区别只在该不该动用户的选择：赠送不覆盖已有到期提醒设置，
     * 新开通默认关闭；通知文案明确是平台赠送。
     *
     * @param orderNo 赠送订单号，用于通知去重与审计
     */
    MembershipVO grant(Long userId, Long planId, String orderNo);

    /**
     * 注册赠送会员：按后台配置的时长直接开一段会员，不关联套餐、不写订单。
     *
     * <p>只在新账号注册成功后调用；已有会员行时静默跳过。开关关闭或时长为 0 时什么都不做。
     */
    void grantRegistrationGift(Long userId);

    /** 开/关到期提醒；没开过会员时抛 404 */
    void setRenewRemind(Long userId, boolean enabled);
}
