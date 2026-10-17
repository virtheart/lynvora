package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * 购买 Agent 额度：只收整数元。
 *
 * <p>10 元 = 1000 Credits，即 1 元 = 100 Credits；最低 1 元。
 * 收整数元是为了让"金额 → Credits"永远整除，不给小数位留四舍五入的口子。
 */
public record CreditPurchaseDTO(
    @NotNull(message = "不能为空")
    @Min(value = 1, message = "最低 1 元")
    @Max(value = 100000, message = "单笔最多 100000 元")
    Integer amountYuan) {
}
