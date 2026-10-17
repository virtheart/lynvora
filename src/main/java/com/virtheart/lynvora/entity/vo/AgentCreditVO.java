package com.virtheart.lynvora.entity.vo;

import java.util.List;

/**
 * 我的 Agent 额度。
 *
 * @param balance 当前余额，= 流水求和；负数只可能来自历史异常，展示层按 0 兜底。
 *               用 int 不用 long：JacksonConfig 会把 Long 序列化成字符串，前端拿到 "200" 就没法算
 * @param ledger  最近若干条流水，倒序
 * @param welcome 新人赠送的当前配置：关着时前端不展示赠送说明，后端也不再发放
 */
public record AgentCreditVO(int balance, List<CreditEntryVO> ledger, WelcomeGrant welcome) {

    /**
     * @param enabled 是否启用新人赠送（后台可关）
     * @param amount  启用时的赠送数量；关闭时给 0
     */
    public record WelcomeGrant(boolean enabled, int amount) {
    }
}
