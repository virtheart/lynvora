package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhPayChannel;

/**
 * 渠道参数出参（后台用）。
 *
 * <p>secret 类型只报「是否已配置」，绝不下发值——密钥出了服务端就再也收不回来。
 */
public record PayChannelItemVO(String channel, String cfgKey, String label, String description,
                               String valueType, Integer sort, boolean configured, String value) {

    public static PayChannelItemVO of(VhPayChannel row) {
        boolean secret = "secret".equals(row.getValueType());
        boolean filled = row.getCfgValue() != null && !row.getCfgValue().isBlank();
        return new PayChannelItemVO(row.getChannel(), row.getCfgKey(), row.getLabel(),
            row.getDescription(), row.getValueType(), row.getSort(), filled,
            secret ? null : row.getCfgValue());
    }
}
