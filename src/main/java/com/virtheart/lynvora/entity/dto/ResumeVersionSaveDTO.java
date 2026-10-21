package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.Size;

/** 保存版本；摘要不填按“手动保存”处理。 */
public record ResumeVersionSaveDTO(
    @Size(max = 255, message = "最长 255 个字符") String changeSummary) {
}
