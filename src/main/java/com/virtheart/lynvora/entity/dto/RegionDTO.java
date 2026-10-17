package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 行政区划新建/修改。{@code id} 为空即新建；层级由父级推导。
 */
public record RegionDTO(
    Long id,

    Long parentId,

    @NotBlank(message = "不能为空")
    @Pattern(regexp = "^\\d{6}$", message = "行政区划代码是 6 位数字")
    String adcode,

    @NotBlank(message = "不能为空")
    @Size(max = 64, message = "最长 64 个字符")
    String name,

    @Size(max = 32, message = "最长 32 个字符")
    String shortName,

    Integer sort) {
}
