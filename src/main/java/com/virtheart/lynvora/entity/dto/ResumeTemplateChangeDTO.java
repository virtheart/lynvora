package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotNull;

/** 更换模板。 */
public record ResumeTemplateChangeDTO(@NotNull(message = "请选择模板") Long templateId) {
}
