package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 渠道参数更新项。渠道由路径参数指定，这里不重复传——同一处信息两个来源必然对不上。
 *
 * <p>{@code cfgValue} 允许为空：secret 类型留空表示「不修改」。
 */
public record PayChannelUpdateDTO(
    @NotBlank(message = "cannot be empty")
    String cfgKey,

    String cfgValue) {
}
