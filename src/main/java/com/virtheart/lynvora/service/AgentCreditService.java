package com.virtheart.lynvora.service;

import com.github.yulichang.base.MPJBaseService;
import com.virtheart.lynvora.entity.VhAgentCredit;
import com.virtheart.lynvora.entity.vo.AgentCreditVO;

public interface AgentCreditService extends MPJBaseService<VhAgentCredit> {

    /** 当前余额 = 流水求和；负数按 0 出参 */
    int balance(Long userId);

    /** 我的额度：余额 + 最近 20 条流水。首次访问时补发新人额度 */
    AgentCreditVO myCredits(Long userId);

    /**
     * 购买额度入账：10 元 = 1000 Credits，最低 1 元。
     *
     * <p>只由支付回调（OrderService.fulfill）与后台线下收款登记调用——都是「钱已确认收到」之后的事。
     * HTTP 层不再暴露这个能力：对外一律走 POST /order 下单，防止白拿。
     *
     * @param orderNo 关联订单号，对账用
     */
    void purchase(Long userId, int amountYuan, String orderNo);

    /**
     * 平台赠送额度入账：数量由运营直接填，金额为 0。
     *
     * @param orderNo 赠送订单号，通知书与流水都按它去重
     */
    void gift(Long userId, int credits, String orderNo);

    /**
     * 补发新人额度。是否发放、发多少都由 vh_config 的 credit.welcome_* 决定；
     * 已发过（唯一索引挡住）时静默返回。
     */
    void grantWelcome(Long userId);

    /**
     * 消耗额度入账（AI 会话按 tokens 计费）。
     *
     * <p>只由会话层在模型响应完成后调用：流式过程中不扣——按实际用量扣，
     * 中断/异常的回合不收费。余额预检在会话层做（余额 &lt;= 0 直接拒绝），
     * 这里不再校验：账面允许临时为负，充值后自然冲抵。
     *
     * @return 入账后的余额
     */
    int consume(Long userId, int credits, String description);

    /**
     * 订单退款冲正：记一条负数流水，不删原购买流水。
     *
     * <p>用户已经把额度用掉时账面会变负——这是事实，不静默抹平；余额展示按 0 兜底，
     * 后续充值自然冲抵。只由订单退款确认调用。
     */
    void refund(Long userId, int credits, String orderNo);

    /** 赠送撤销冲正：负数流水，类型 revoke，与付费订单退款区分开 */
    void revokeGift(Long userId, int credits, String orderNo);
}
