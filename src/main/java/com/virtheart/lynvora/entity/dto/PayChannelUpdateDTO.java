package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 渠道参数更新。secret 传空串表示「不修改」——不然每次打开后台再保存都会把密钥覆盖成空。
 */
public record PayChannelUpdateDTO(
    @NotBlank(message = "不能为空")
    String channel,

    @NotBlank(message = "不能为空")
    String cfgKey,

    String cfgValue) {
}
