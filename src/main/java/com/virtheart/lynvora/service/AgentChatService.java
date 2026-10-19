package com.virtheart.lynvora.service;

import com.virtheart.lynvora.entity.dto.AgentChatDTO;
import com.virtheart.lynvora.entity.vo.ConversationVO;
import com.virtheart.lynvora.entity.vo.MessageVO;
import java.util.List;
import java.util.Map;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Agent 会话与流式对话。
 *
 * <p>真正的数据边界都在服务端：模型解析、上下文组装、扣费都在这层完成，
 * 前端只负责把用户输入和 SSE 事件流接住。
 */
public interface AgentChatService {

    /** 我的会话列表（按最后消息时间倒序） */
    List<ConversationVO> conversations(Long userId);

    /** 新建会话 */
    ConversationVO create(Long userId, String title, Long modelId);

    /** 删除会话（逻辑删，消息随之不再可见） */
    void remove(Long userId, Long conversationId);

    /** 会话消息（按 seq 升序） */
    List<MessageVO> messages(Long userId, Long conversationId);

    /**
     * 发起一轮流式对话。
     *
     * <p>SSE 事件：{@code delta}（增量文本）→ {@code done}（tokens/扣费/余额），
     * 出错时 {@code error}。校验（会话归属、余额、模型可用性）在建立 emitter 前完成，
     * 失败走普通 JSON 错误通道而不是 SSE 事件——调用方拿到错误码才能针对性提示。
     */
    SseEmitter chat(Long userId, AgentChatDTO dto);

    /**
     * 恢复一个因等待用户确认而暂停的回合。
     *
     * @param approved true=用户确认执行（工具真正落库后模型继续），false=用户取消
     */
    SseEmitter resume(Long userId, String suspendId, boolean approved);
}
