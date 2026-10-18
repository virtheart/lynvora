package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** 验证通道 + 验证码：解绑微信这类「选通道验证身份」的操作 */
public record ProviderCodeDTO(
    @NotBlank(message = "不能为空") String provider,
    @NotBlank(message = "不能为空")
    @Pattern(regexp = "\\d{6}", message = "验证码为 6 位数字")
    String code) {
}
