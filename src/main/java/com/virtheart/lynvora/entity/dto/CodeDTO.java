package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** 验证码入参：解绑类敏感操作的确认凭据 */
public record CodeDTO(
    @NotBlank(message = "不能为空")
    @Pattern(regexp = "\\d{6}", message = "验证码为 6 位数字")
    String code) {
}
