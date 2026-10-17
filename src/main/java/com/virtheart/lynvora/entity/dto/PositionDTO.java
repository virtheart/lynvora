package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/**
 * 岗位新建/修改。{@code id} 为空即新建，非空即修改。
 *
 * <p>字段与 {@code vh_position} 一一对应，不多也不少：表里没有的（城市、薪资、专业清单……）
 * 这里就不收，收了也存不下。
 */
public record PositionDTO(
    Long id,

    @NotNull(message = "不能为空")
    Long companyId,

    @Size(max = 12, message = "最长 12 个字符")
    String cityCode,

    @NotBlank(message = "不能为空")
    @Size(max = 128, message = "最长 128 个字符")
    String title,

    @Min(value = 2000, message = "不能早于 2000")
    @Max(value = 2100, message = "不能晚于 2100")
    Integer batchYear,

    @Size(max = 16, message = "最长 16 个字符")
    String batchSeason,

    @Size(max = 16, message = "最长 16 个字符")
    String educationFloor,

    @Size(max = 64, message = "最长 64 个字符")
    String ageRequirement,

    @Size(max = 128, message = "最长 128 个字符")
    String experienceRequirement,

    @Size(max = 8000, message = "最长 8000 个字符")
    String requirements,

    LocalDate deadline,

    @Size(max = 512, message = "最长 512 个字符")
    String sourceUrl,

    @Size(max = 512, message = "最长 512 个字符")
    String applyUrl) {
}
