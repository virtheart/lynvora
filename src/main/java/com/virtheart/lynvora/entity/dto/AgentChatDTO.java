package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 发起一轮对话的入参。conversationId 为空 = 新开会话（标题取本条输入截断）；
 * modelId 为空 = 用系统默认模型（priority 最高）。
 *
 * <p>webSearch 为 true 时先跑一轮检索（站内岗位库 + 联网），把命中项作为来源推给前端
 * 并写进模型上下文。
 *
 * <p>effort 是思考等级：low / medium / high / ultra，映射到上游的 reasoning_effort
 * 与 thinking_budget；为空按 medium 处理。
 */
public record AgentChatDTO(Long conversationId,
                           @NotBlank(message = "不能为空") String content,
                           Long modelId,
                           Boolean webSearch,
                           String effort) {
}
