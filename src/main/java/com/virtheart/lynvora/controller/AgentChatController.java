package com.virtheart.lynvora.controller;

import cn.dev33.satoken.stp.StpUtil;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.AgentChatDTO;
import com.virtheart.lynvora.entity.vo.AgentModelVO;
import com.virtheart.lynvora.entity.vo.ConversationVO;
import com.virtheart.lynvora.entity.vo.MessageVO;
import com.virtheart.lynvora.service.AgentActionService;
import com.virtheart.lynvora.service.AgentChatService;
import com.virtheart.lynvora.service.LlmModelService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Agent 会话端点。流式对话 {@code POST /agent/chat} 返回 SSE 裸流（不走 Result 包装），
 * 校验失败时由全局异常处理器按普通 JSON 错误返回——前端按 Content-Type 分流处理。
 */
@RestController
@RequestMapping("/agent")
@RequiredArgsConstructor
public class AgentChatController {

    private final AgentChatService agentChatService;

    private final AgentActionService agentActionService;

    private final LlmModelService llmModelService;

    @GetMapping("/conversations")
    public Result<List<ConversationVO>> conversations() {
        return Result.ok(agentChatService.conversations(StpUtil.getLoginIdAsLong()));
    }

    public record CreateConversationDTO(String title, Long modelId) {
    }

    @PostMapping("/conversations")
    public Result<ConversationVO> create(@RequestBody CreateConversationDTO dto) {
        return Result.ok(agentChatService.create(StpUtil.getLoginIdAsLong(),
            dto == null ? null : dto.title(), dto == null ? null : dto.modelId()));
    }

    @DeleteMapping("/conversations/{id}")
    public Result<Void> remove(@PathVariable Long id) {
        agentChatService.remove(StpUtil.getLoginIdAsLong(), id);
        return Result.ok();
    }

    @GetMapping("/conversations/{id}/messages")
    public Result<List<MessageVO>> messages(@PathVariable Long id) {
        return Result.ok(agentChatService.messages(StpUtil.getLoginIdAsLong(), id));
    }

    /** 可用模型清单（会话界面的模型选择器） */
    @GetMapping("/models")
    public Result<List<AgentModelVO>> models() {
        return Result.ok(llmModelService.listEnabledForUser());
    }

    /**
     * 执行一条待确认动作。前端在确认卡片里点击「确认写入」时调用；
     * 模型自己调不到这里——它没有 HTTP 客户端，也只能 propose。
     */
    @PostMapping("/actions/{id}/apply")
    public Result<AgentActionService.Applied> applyAction(@PathVariable Long id) {
        return Result.ok(agentActionService.apply(StpUtil.getLoginIdAsLong(), id));
    }

    @PostMapping("/actions/{id}/reject")
    public Result<Void> rejectAction(@PathVariable Long id) {
        agentActionService.reject(StpUtil.getLoginIdAsLong(), id);
        return Result.ok();
    }

    /** 流式对话：SSE 裸流，事件 delta / done / error */
    @PostMapping(path = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chat(@Valid @RequestBody AgentChatDTO dto) {
        return agentChatService.chat(StpUtil.getLoginIdAsLong(), dto);
    }
}
