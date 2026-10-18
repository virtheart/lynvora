package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhLlmModel;
import java.math.BigDecimal;

/**
 * 后台模型出参。api_key 永不回显原值：configured 表示已配置，masked 是掩码尾号
 * （与支付渠道密钥同一口径），更新时 key 留空表示不修改。
 */
public record LlmModelVO(Long id, String provider, String modelCode, String displayName,
                         String baseUrl, String maskedKey, boolean configured,
                         Integer priority, Integer maxConcurrency, Integer status,
                         Integer enableThinking, BigDecimal inputPrice, BigDecimal outputPrice,
                         BigDecimal creditInput, BigDecimal creditOutput, String remark) {

    public static LlmModelVO of(VhLlmModel m) {
        String key = m.getApiKey();
        String masked = key == null || key.length() < 8
            ? null : key.substring(0, 5) + "****" + key.substring(key.length() - 4);
        return new LlmModelVO(m.getId(), m.getProvider(), m.getModelCode(), m.getDisplayName(),
            m.getBaseUrl(), masked, key != null && !key.isBlank(), m.getPriority(),
            m.getMaxConcurrency(), m.getStatus(), m.getEnableThinking(),
            m.getInputPrice(), m.getOutputPrice(), m.getCreditInput(), m.getCreditOutput(),
            m.getRemark());
    }
}
