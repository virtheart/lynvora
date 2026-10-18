package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;

/**
 * 模型新建/更新入参。更新时 {@code apiKey} 允许为空 = 不修改密钥。
 */
public record LlmModelUpsertDTO(
    @NotBlank(message = "不能为空") String provider,
    @NotBlank(message = "不能为空") String modelCode,
    @NotBlank(message = "不能为空") String displayName,
    @NotBlank(message = "不能为空") String baseUrl,
    String apiKey,
    Integer priority,
    Integer maxConcurrency,
    Integer status,
    Integer enableThinking,
    BigDecimal inputPrice,
    BigDecimal outputPrice,
    /** 售出价 Credits/百万tokens；null = 按成本透传 */
    BigDecimal creditInput,
    BigDecimal creditOutput,
    String remark) {
}
