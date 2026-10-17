package com.virtheart.lynvora.service;

import com.github.yulichang.base.MPJBaseService;
import com.virtheart.lynvora.entity.VhMembership;
import com.virtheart.lynvora.entity.vo.MembershipVO;

public interface MembershipService extends MPJBaseService<VhMembership> {

    /** 我的会员；没买过返回 null，前端按未开通展示 */
    MembershipVO current(Long userId);

    /**
     * 订阅套餐。有效期从「现有到期时间」顺延，没到期过就从现在起算。
     *
     * <p>当前没有接支付网关：调用即生效，属于开发期行为。接支付后这里要改成
     * 「下单 → 支付回调确认 → 才顺延」，否则任何人都能白拿会员。
     */
    MembershipVO subscribe(Long userId, Long planId);
}
