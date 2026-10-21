package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 后台新建/编辑模板。编码创建后不可改，编辑时传原值。 */
public record ResumeTemplateDTO(
    @NotBlank(message = "不能为空") @Size(max = 64, message = "最长 64 个字符") String code,
    @NotBlank(message = "不能为空") @Size(max = 64, message = "最长 64 个字符") String name,
    @NotBlank(message = "不能为空") String categoryCode,
    @Size(max = 255, message = "最长 255 个字符") String description,
    Long coverFileId,
    @NotNull(message = "配置不能为空") Object config,
    @NotBlank(message = "不能为空") String tier,
    Integer recommended,
    Integer sort) {
}
