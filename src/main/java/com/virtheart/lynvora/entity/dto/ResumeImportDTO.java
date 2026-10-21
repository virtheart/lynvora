package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/** 从个人信息导入选中章节：intent / summary / educations / experiences / skills。 */
public record ResumeImportDTO(
    @NotEmpty(message = "请选择要导入的章节") List<String> sections) {
}
