package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhAgentMessage;
import java.util.Date;

/**
 * 消息出参：assistant 消息带模型快照与用量（前端可展示「本条消耗」），
 * 以及思考链原文（前端「思考过程」面板回看历史时要用）。
 *
 * <p>卡片、检索步骤与引用来源都以 JSON 字符串原样出参，前端按各自的形状解析——
 * 这三样都是服务端生成的展示结构，不另立出参模型。
 */
public record MessageVO(Long id, Integer seq, String role, String content, String reasoning,
                        String ui, String steps, String sources, String modelCode,
                        Integer inputTokens, Integer outputTokens,
                        Integer credits, Date createTime) {

    public static MessageVO of(VhAgentMessage row) {
        return new MessageVO(row.getId(), row.getSeq(), row.getRole(), row.getContent(),
            row.getReasoning(), row.getUiPayload(), row.getStepsPayload(), row.getSourcesPayload(),
            row.getModelCode(), row.getInputTokens(), row.getOutputTokens(),
            row.getCredits(), row.getCreateTime());
    }
}
