package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhConfig;

/**
 * 配置项出参。
 *
 * @param value     配置值。{@code secret} 类型永远是 null——掩码也不给，
 *                  前端只需要知道「配过了没有」，把半截密码摆到页面上没有意义
 * @param configured 是否已填过值（secret 类型靠它提示「已配置，留空不修改」）
 */
public record ConfigItemVO(String key, String group, String label, String description, String valueType,
                           String value, int sort, boolean configured) {

    public static ConfigItemVO of(VhConfig config) {
        boolean secret = "secret".equals(config.getValueType());
        String raw = config.getCfgValue();
        return new ConfigItemVO(config.getCfgKey(), config.getCfgGroup(), config.getLabel(),
            config.getDescription(), config.getValueType(), secret ? null : raw,
            config.getSort() == null ? 0 : config.getSort(),
            raw != null && !raw.isBlank());
    }
}
