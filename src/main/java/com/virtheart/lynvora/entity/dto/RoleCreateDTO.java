package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 新建角色。角色码是权限判断的字面量，只允许小写字母开头——后台的 @SaCheckRole 直接引用它。
 */
public record RoleCreateDTO(
    @NotBlank(message = "不能为空")
    @Pattern(regexp = "^[a-z][a-z0-9_-]{1,31}$", message = "只能用小写字母、数字、下划线或短横线，且以字母开头，2-32 位")
    String code,

    @NotBlank(message = "不能为空")
    @Size(max = 64, message = "最长 64 个字符")
    String name,

    @Size(max = 255, message = "最长 255 个字符")
    String remark) {
}
