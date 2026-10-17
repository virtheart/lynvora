package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 字典节点新建/修改。{@code id} 为空即新建；层级由父节点推导，不由调用方指定。
 */
public record DictDTO(
    Long id,

    @NotBlank(message = "不能为空")
    @Size(max = 32, message = "最长 32 个字符")
    String type,

    Long parentId,

    @NotBlank(message = "不能为空")
    @Pattern(regexp = "^[A-Za-z0-9_-]{1,32}$", message = "只能用小写/大写字母、数字、下划线或短横线")
    String code,

    @NotBlank(message = "不能为空")
    @Size(max = 64, message = "最长 64 个字符")
    String name,

    Integer sort) {
}
