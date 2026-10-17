package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 招录主体新建/修改。{@code id} 为空即新建，非空即修改。
 */
public record CompanyDTO(
    Long id,

    @NotBlank(message = "不能为空")
    @Size(max = 128, message = "最长 128 个字符")
    String name,

    @NotBlank(message = "不能为空")
    @Size(max = 128, message = "最长 128 个字符")
    String fullName,

    @NotBlank(message = "不能为空")
    @Size(max = 32, message = "最长 32 个字符")
    String industryCode,

    @NotBlank(message = "不能为空")
    @Size(max = 16, message = "最长 16 个字符")
    String ownership,

    @Size(max = 5000, message = "最长 5000 个字符")
    String about) {
}
