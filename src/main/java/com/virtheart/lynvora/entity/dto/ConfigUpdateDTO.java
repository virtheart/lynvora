package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 单条配置更新。
 *
 * @param value 新值；secret 类型留空表示「保持原值」，不传等于清空是两回事
 */
public record ConfigUpdateDTO(@NotBlank(message = "不能为空") String key, String value) {
}
