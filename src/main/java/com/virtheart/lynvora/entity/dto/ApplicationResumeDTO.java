package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotNull;

/** 投递关联简历；不传版本号取该简历最新版本。 */
public record ApplicationResumeDTO(
    @NotNull(message = "请选择简历") Long resumeId,
    Integer versionNo) {
}
