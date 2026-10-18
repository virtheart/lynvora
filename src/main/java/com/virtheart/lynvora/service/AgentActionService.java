package com.virtheart.lynvora.service;

import com.virtheart.lynvora.entity.VhAgentAction;
import com.virtheart.lynvora.entity.vo.ProfileVO;

/**
 * AI 待确认动作：提议 → 用户确认 → 执行 → 记账。
 *
 * <p>这是「写操作必须授权」的落点。模型只能 propose，执行只发生在 apply，
 * 而 apply 只能由用户点确认卡片触发（前端调 /agent/actions/{id}/apply）。
 */
public interface AgentActionService {

    VhAgentAction propose(Long userId, String kind, String section, String payload, String summary);

    Applied apply(Long userId, Long actionId);

    void reject(Long userId, Long actionId);

    /** 执行结果：kind 决定 profile 有没有值 */
    record Applied(String kind, ProfileVO profile) {
    }
}
