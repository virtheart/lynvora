package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhAgentMessage;
import java.util.Date;

/**
 * 消息出参：assistant 消息带模型快照与用量（前端可展示「本条消耗」），
 * 以及思考链原文（前端「思考过程」面板回看历史时要用）。
 */
public record MessageVO(Long id, Integer seq, String role, String content, String reasoning,
                        String ui, String modelCode, Integer inputTokens, Integer outputTokens,
                        Integer credits, Date createTime) {

    public static MessageVO of(VhAgentMessage row) {
        return new MessageVO(row.getId(), row.getSeq(), row.getRole(), row.getContent(),
            row.getReasoning(), row.getUiPayload(), row.getModelCode(), row.getInputTokens(),
            row.getOutputTokens(), row.getCredits(), row.getCreateTime());
    }
}
