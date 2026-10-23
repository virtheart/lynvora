package com.virtheart.lynvora.service.impl;

/**
 * 工具入参解析：模型给的是字符串，ID 先过这一层再进服务。
 *
 * <p>解析规则只有一份，写工具与读工具共用，避免同一份 ID 在两处得到不同解释。
 */
final class AgentToolArgs {

    private AgentToolArgs() {
    }

    /** 单个 ID；空串或非数字返回 null */
    static Long parseId(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
