package com.virtheart.lynvora.entity.vo;

import java.util.List;

/**
 * 我的 Agent 额度。
 *
 * @param balance 当前余额，= 流水求和；负数只可能来自历史异常，展示层按 0 兜底
 * @param ledger  最近若干条流水，倒序
 */
public record AgentCreditVO(long balance, List<CreditEntryVO> ledger) {
}
