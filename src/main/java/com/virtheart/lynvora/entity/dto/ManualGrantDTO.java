package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * 后台登记线下收款：钱在支付宝/微信之外收到（现金、数字人民币、对公转账等）。
 *
 * <p>会员金额以套餐价为准，额度金额由运营填实收；两种都必须留收款凭证号，
 * 同一凭证号只能登记一次，防止把一笔收款记成两单。
 */
public record ManualGrantDTO(
    @NotNull(message = "请选择用户")
    Long userId,

    @NotBlank(message = "请选择权益类型")
    String kind,

    Long planId,

    @Min(value = 1, message = "最低 1 元")
    Integer amountYuan,

    @NotBlank(message = "请填写收款凭证号")
    String receiptNo,

    String remark) {

    public boolean membershipOrder() {
        return "membership".equals(kind);
    }

    public boolean creditOrder() {
        return "credit".equals(kind);
    }
}
