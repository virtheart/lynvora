package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.Size;

/** 复制简历；标题不填按“原标题 副本”处理。 */
public record ResumeDuplicateDTO(
    @Size(max = 80, message = "最长 80 个字符") String title) {
}
