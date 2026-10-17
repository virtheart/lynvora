package com.virtheart.lynvora.entity.vo;

import java.math.BigDecimal;

/**
 * 额度购买结果。
 *
 * @param grantedCredits 本次到账的 Credits
 * @param balance        购买后的余额
 */
public record CreditPurchaseVO(long balance, int grantedCredits, BigDecimal amountYuan) {
}
