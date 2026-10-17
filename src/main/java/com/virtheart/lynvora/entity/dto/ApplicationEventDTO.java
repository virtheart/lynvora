package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/**
 * 追加一条投递事件。
 *
 * @param at 发生日期；不传取今天。填未来日期表示排期
 */
public record ApplicationEventDTO(
    @NotBlank(message = "不能为空")
    String stage,

    @Size(max = 64, message = "最长 64 个字符")
    String step,

    LocalDate at,

    @Size(max = 500, message = "最长 500 个字符")
    String note) {
}
