package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * 后台赠送权益：不收钱，只记赠送原因与操作人。
 *
 * <p>requestId 由前端每次打开表单生成，重复提交按它幂等——连点两下不会发两份。
 * 会员赠送不改变用户已有的到期提醒设置；额度赠送由运营直接填 Credits。
 */
public record GiftGrantDTO(
    @NotBlank(message = "缺少请求幂等号")
    String requestId,

    @NotNull(message = "请选择用户")
    Long userId,

    @NotBlank(message = "请选择权益类型")
    String kind,

    Long planId,

    @Min(value = 1, message = "赠送额度至少 1 Credits")
    Integer credits,

    @NotBlank(message = "请填写赠送原因")
    String reason) {

    public boolean membershipGift() {
        return "membership".equals(kind);
    }

    public boolean creditGift() {
        return "credit".equals(kind);
    }
}
