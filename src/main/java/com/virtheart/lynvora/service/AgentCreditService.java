package com.virtheart.lynvora.service;

import com.github.yulichang.base.MPJBaseService;
import com.virtheart.lynvora.entity.VhAgentCredit;
import com.virtheart.lynvora.entity.vo.AgentCreditVO;
import com.virtheart.lynvora.entity.vo.CreditPurchaseVO;

public interface AgentCreditService extends MPJBaseService<VhAgentCredit> {

    /** 当前余额 = 流水求和；负数按 0 出参 */
    long balance(Long userId);

    /** 我的额度：余额 + 最近 20 条流水。首次访问时补发新人额度 */
    AgentCreditVO myCredits(Long userId);

    /**
     * 购买额度：10 元 = 1000 Credits，最低 1 元。
     *
     * <p>当前没有接支付网关：调用即入账，属于开发期行为。接支付后必须改成
     * 「下单 → 支付回调确认 → 才写入流水」。
     */
    CreditPurchaseVO purchase(Long userId, int amountYuan);

    /** 补发新人额度；已发过（唯一索引挡住）时静默返回 */
    void grantWelcome(Long userId);
}
