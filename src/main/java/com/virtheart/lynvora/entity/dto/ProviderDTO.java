package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotBlank;

/** 验证通道选择：email / phone。短信通道未开通，phone 会被服务端明确拒绝 */
public record ProviderDTO(@NotBlank(message = "不能为空") String provider) {
}
