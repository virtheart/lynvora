package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * 设置用户名。格式在 DTO 卡一道、service 再卡一道：
 * 这里挡明显乱传，service 挡业务规则（一次性、占用）。
 */
public record UsernameDTO(
    @NotBlank(message = "不能为空")
    @Pattern(regexp = "[A-Za-z0-9_-]{3,32}", message = "3-32 位字母数字下划线中划线")
    String username) {
}
