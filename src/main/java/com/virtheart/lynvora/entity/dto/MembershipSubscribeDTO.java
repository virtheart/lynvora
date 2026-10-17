package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotNull;

/** 订阅套餐。一期只收套餐 ID，价格与有效期以库里的套餐为准，不信客户端传的任何金额 */
public record MembershipSubscribeDTO(@NotNull(message = "不能为空") Long planId) {
}
