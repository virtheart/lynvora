package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.Size;

/** 只改简历标题；空标题按“我的简历”处理。 */
public record ResumeTitleDTO(@Size(max = 80, message = "最长 80 个字符") String title) {
}
