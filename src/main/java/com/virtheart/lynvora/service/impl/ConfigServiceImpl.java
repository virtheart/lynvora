package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.entity.VhConfig;
import com.virtheart.lynvora.entity.dto.ConfigUpdateDTO;
import com.virtheart.lynvora.entity.vo.ConfigItemVO;
import com.virtheart.lynvora.mapper.VhConfigMapper;
import com.virtheart.lynvora.service.ConfigService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ConfigServiceImpl extends MPJBaseServiceImpl<VhConfigMapper, VhConfig> implements ConfigService {

    @Override
    public String get(String key) {
        VhConfig config = find(key);
        return config == null ? null : config.getCfgValue();
    }

    @Override
    public String get(String key, String fallback) {
        String value = get(key);
        return value == null || value.isBlank() ? fallback : value;
    }

    @Override
    public int getInt(String key, int fallback) {
        String value = get(key);
        try {
            return value == null || value.isBlank() ? fallback : Integer.parseInt(value.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    @Override
    public boolean getBool(String key, boolean fallback) {
        String value = get(key);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return "1".equals(value.trim()) || "true".equalsIgnoreCase(value.trim());
    }

    @Override
    public Map<String, String> group(String group) {
        Map<String, String> values = new HashMap<>();
        for (VhConfig config : list(Wrappers.<VhConfig>lambdaQuery().eq(VhConfig::getCfgGroup, group))) {
            values.put(config.getCfgKey(), config.getCfgValue());
        }
        return values;
    }

    @Override
    public List<ConfigItemVO> listAll() {
        return list(Wrappers.<VhConfig>lambdaQuery()
                .orderByAsc(VhConfig::getCfgGroup)
                .orderByAsc(VhConfig::getSort))
            .stream().map(ConfigItemVO::of).toList();
    }

    @Override
    @Transactional
    public void updateBatch(List<ConfigUpdateDTO> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        for (ConfigUpdateDTO item : items) {
            String key = item.key() == null ? "" : item.key().trim();
            VhConfig config = find(key);
            if (config == null) {
                throw new BizException("未知配置项：" + key);
            }
            boolean secret = "secret".equals(config.getValueType());
            String value = item.value() == null ? null : item.value().trim();

            // secret 留空 = 保持原值。不这样处理的话，前端拿不到原值，一保存就把密码洗成空串
            if (secret && (value == null || value.isEmpty())) {
                continue;
            }
            validate(config, value);

            update(Wrappers.<VhConfig>lambdaUpdate()
                .eq(VhConfig::getId, config.getId())
                .set(VhConfig::getCfgValue, value));
        }
    }

    private VhConfig find(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        return getOne(Wrappers.<VhConfig>lambdaQuery().eq(VhConfig::getCfgKey, key), false);
    }

    /** 按声明的类型校验：配置写错要当场报，而不是等第一次发信才发现端口不是数字 */
    private static void validate(VhConfig config, String value) {
        String type = config.getValueType() == null ? "string" : config.getValueType();
        if (value == null || value.isEmpty()) {
            return;
        }
        switch (type) {
            case "number" -> {
                try {
                    Integer.parseInt(value);
                } catch (NumberFormatException cause) {
                    throw new BizException(config.getLabel() + " 必须是整数");
                }
            }
            case "boolean" -> {
                if (!"0".equals(value) && !"1".equals(value)) {
                    throw new BizException(config.getLabel() + " 只能是 0 或 1");
                }
            }
            default -> {
                // string / secret 不设限
            }
        }
        if ("mail.smtp_security".equals(config.getCfgKey()) && !"ssl".equals(value) && !"starttls".equals(value)) {
            throw new BizException("SMTP 加密方式只能是 ssl 或 starttls");
        }
    }
}
