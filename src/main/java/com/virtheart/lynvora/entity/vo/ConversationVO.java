package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhAgentConversation;
import java.util.Date;

/** 会话出参 */
public record ConversationVO(Long id, String title, Long modelId,
                             Date lastMessageAt, Date createTime) {

    public static ConversationVO of(VhAgentConversation row) {
        return new ConversationVO(row.getId(), row.getTitle(), row.getModelId(),
            row.getLastMessageAt(), row.getCreateTime());
    }
}
