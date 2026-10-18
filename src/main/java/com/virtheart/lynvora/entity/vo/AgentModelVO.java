package com.virtheart.lynvora.entity.vo;

/**
 * 用户端模型清单项：只给展示与选择需要的字段，密钥与价格成本口径不下发。
 */
public record AgentModelVO(Long id, String modelCode, String displayName,
                           String provider, boolean thinking) {
}
