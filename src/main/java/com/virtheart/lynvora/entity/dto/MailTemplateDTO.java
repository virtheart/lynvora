package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 邮件模板新建 / 修改。{@code id} 为空即新建 */
public record MailTemplateDTO(
    Long id,

    @NotBlank(message = "不能为空")
    @Pattern(regexp = "^[a-z0-9_]{2,64}$", message = "只能用小写字母、数字和下划线")
    String code,

    @NotBlank(message = "不能为空")
    @Size(max = 64, message = "最长 64 个字符")
    String name,

    @NotBlank(message = "不能为空")
    @Size(max = 255, message = "最长 255 个字符")
    String subject,

    @NotBlank(message = "不能为空")
    String body,

    @Size(max = 255, message = "最长 255 个字符")
    String variables) {
}
