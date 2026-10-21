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
     * 订阅套餐。有效期从「现有到期时间」顺延，没到期过就从现在起算。
     *
     * <p>当前没有接支付网关：调用即生效，属于开发期行为。接支付后这里要改成
     * 「下单 → 支付回调确认 → 才顺延」，否则任何人都能白拿会员。
     */
    /**
     * 订阅/开通会员。
     *
     * @param autoRenew 用户是否选择「到期自动续订」；null 按 false 处理（内部补数场景）
     */
    MembershipVO subscribe(Long userId, Long planId, boolean autoRenew);

    /** 开/关到期自动续订；没开过会员时由控制器挡掉 */
    void setAutoRenew(Long userId, boolean enabled);
}
