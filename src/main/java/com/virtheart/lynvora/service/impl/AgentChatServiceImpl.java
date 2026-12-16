package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.virtheart.lynvora.core.llm.AgentSystemPrompt;
import com.virtheart.lynvora.core.llm.CreditPricing;
import com.virtheart.lynvora.core.llm.LlmModelCatalog;
import com.virtheart.lynvora.core.llm.LlmModelFactory;
import com.virtheart.lynvora.core.llm.LlmModelRouter;
import com.virtheart.lynvora.core.metrics.LynvoraMetrics;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.web.TraceContext;
import com.virtheart.lynvora.entity.VhAgentConversation;
import com.virtheart.lynvora.entity.VhAgentMessage;
import com.virtheart.lynvora.entity.VhApplication;
import com.virtheart.lynvora.entity.VhLlmModel;
import com.virtheart.lynvora.entity.dto.AgentChatDTO;
import com.virtheart.lynvora.entity.vo.AgentModelVO;
import com.virtheart.lynvora.entity.vo.ConversationVO;
import com.virtheart.lynvora.entity.vo.MessageVO;
import com.virtheart.lynvora.entity.vo.ResumeVO;
import com.virtheart.lynvora.mapper.VhAgentConversationMapper;
import com.virtheart.lynvora.mapper.VhAgentMessageMapper;
import com.virtheart.lynvora.service.AgentChatService;
import com.virtheart.lynvora.service.AgentCreditService;
import com.virtheart.lynvora.service.ApplicationService;
import com.virtheart.lynvora.service.MembershipService;
import com.virtheart.lynvora.service.ResumeService;
import com.virtheart.lynvora.service.LlmModelService;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.ConfirmResult;
import io.agentscope.core.event.ModelCallEndEvent;
import io.agentscope.core.event.RequireUserConfirmEvent;
import io.agentscope.core.event.TextBlockDeltaEvent;
import io.agentscope.core.event.ThinkingBlockDeltaEvent;
import io.agentscope.core.event.ToolCallStartEvent;
import io.agentscope.core.event.ToolResultEndEvent;
import io.agentscope.core.message.ContentBlock;
import io.agentscope.core.message.GenerateReason;
import io.agentscope.core.message.ToolResultState;
import io.agentscope.core.message.ToolUseBlock;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.tool.Toolkit;
import io.sentry.Sentry;
import io.sentry.protocol.User;
import io.sentry.reactor.SentryReactorUtils;
import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Sinks;

/**
 * 会话实现：模型解析、上下文组装、流式转发与扣费都在这层完成。
 *
 * <p>调用链：{@link LlmModelRouter}（AgentScope Model 抽象，多候选降级）→
 * {@code Flux<ChatResponse>} → 增量经 SSE 推给前端 → 回合结束按 usage 扣 Credits。
 * 响应块分两类下发：{@code thinking} 块走 reasoning 事件（前端折叠成「思考过程」），
 * {@code text} 块走 delta 事件（正文）。两者都落库，但思考链不进正文、也不单独计费——
 * DeepSeek 的计费口径本就把它并入输出 tokens，由 usage 统一体现。
 *
 * <p>流式过程中不扣费：只有自然跑完的回合才按 usage 结算。用户点「停止生成」会真正取消
 * 上游模型流，没拿到最终 usage 的回合不扣费；已生成的部分输出仍然落库，用户至少能看到
 * 模型说了什么。客户端在流结束后才断开，不影响这次结算。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentChatServiceImpl implements AgentChatService {

    /** 喂给模型的最近消息条数上限（条数截断，1M 上下文模型用不到 token 级裁剪） */
    private static final int HISTORY_LIMIT = 20;

    /** 单条输入上限：挡住拿会话当网盘的用法，公告级长文也用不到 8000 字 */
    private static final int MAX_INPUT_CHARS = 8000;

    /** SSE 超时：一次回合的硬上限，到了 emitter 自己断，前端按 error 处理 */
    private static final long SSE_TIMEOUT_MS = 180_000L;

    /** 会话标题上限：取首条输入的这么多个字 */
    private static final int TITLE_MAX_CHARS = 24;

    private final VhAgentConversationMapper conversationMapper;

    private final VhAgentMessageMapper messageMapper;

    private final AgentCreditService creditService;

    private final LlmModelService llmModelService;

    private final LlmModelCatalog catalog;

    private final LlmModelFactory factory;

    private final ApplicationService applicationService;

    private final ResumeService resumeService;

    private final MembershipService membershipService;

    private final AgentToolkitFactory toolkitFactory;

    private final AgentToolPresentation presentation;

    private final AgentTurnRegistry turnRegistry;

    private final AgentTurnGuard turnGuard;

    private final LynvoraMetrics metrics;

    /** 上下文里没有现成的 ObjectMapper bean：序列化只在会话层用，静态单例即可 */
    private static final ObjectMapper objectMapper = new ObjectMapper();

    /** 回合工作线程：模型流与 SSE 转发都在这里跑，不占 Tomcat 工作线程 */
    private final ExecutorService chatExecutor = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "agent-chat");
        thread.setDaemon(true);
        return thread;
    });

    @Override
    public List<ConversationVO> conversations(Long userId) {
        return conversationMapper.selectList(Wrappers.<VhAgentConversation>lambdaQuery()
                .eq(VhAgentConversation::getUserId, userId)
                .orderByDesc(VhAgentConversation::getLastMessageAt)
                .orderByDesc(VhAgentConversation::getCreateTime))
            .stream().map(ConversationVO::of).toList();
    }

    @Override
    public ConversationVO create(Long userId, String title, Long modelId) {
        VhAgentConversation row = new VhAgentConversation();
        row.setUserId(userId);
        row.setTitle(normalizeTitle(title));
        row.setModelId(modelId);
        conversationMapper.insert(row);
        return ConversationVO.of(row);
    }

    @Override
    public void remove(Long userId, Long conversationId) {
        VhAgentConversation conversation = owned(userId, conversationId);
        conversationMapper.deleteById(conversation.getId());
    }

    @Override
    public List<MessageVO> messages(Long userId, Long conversationId) {
        VhAgentConversation conversation = owned(userId, conversationId);
        return messageMapper.selectList(Wrappers.<VhAgentMessage>lambdaQuery()
                .eq(VhAgentMessage::getConversationId, conversation.getId())
                .orderByAsc(VhAgentMessage::getSeq))
            .stream().map(MessageVO::of).toList();
    }

    @Override
    public SseEmitter chat(Long userId, AgentChatDTO dto) {
        String content = dto.content() == null ? "" : dto.content().trim();
        if (content.isEmpty()) {
            throw new BizException("内容不能为空");
        }
        if (content.length() > MAX_INPUT_CHARS) {
            throw new BizException("单条内容不能超过 " + MAX_INPUT_CHARS + " 字");
        }
        // 并发闸：并发回合各自都能通过余额预检，不限制就能把余额刷成大额负数。
        // 放在写用户消息之前——被挡下的请求不该在会话里留下一条没有回复的消息。
        if (!turnGuard.tryAcquire(userId)) {
            throw new BizException(429, "当前有多个对话正在进行，请稍后再试");
        }
        boolean handedOff = false;
        try {
            VhAgentConversation conversation = dto.conversationId() == null
                ? insertConversation(userId, content, dto.modelId())
                : owned(userId, dto.conversationId());

            // 用户消息先落库再组装上下文：回合失败它也在，会话历史不缺这一环
            VhAgentMessage userMsg = new VhAgentMessage();
            userMsg.setConversationId(conversation.getId());
            userMsg.setUserId(userId);
            userMsg.setSeq(nextSeq(conversation.getId()));
            userMsg.setRole("user");
            userMsg.setContent(content);
            messageMapper.insert(userMsg);
            touchConversation(conversation.getId());

            List<Msg> history = historyOf(conversation.getId());
            SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
            VhLlmModel model = llmModelService.resolve(
                dto.modelId() != null ? dto.modelId() : conversation.getModelId());

            long start = System.currentTimeMillis();
            metrics.turnStarted();
            log.info("回合开始: conversation={} model={} webSearch={} effort={} contentLen={}",
                conversation.getId(), model.getModelCode(), Boolean.TRUE.equals(dto.webSearch()),
                dto.effort(), content.length());
            // 额度用尽：不起模型回合，用一张额度卡把这句话接住。
            // 直接报 409 会让用户只看到一句错误，看不到在哪充值。
            boolean noCredits = creditService.balance(userId) <= 0;
            // 回合跑在自建线程池里，MDC 与 Sentry scope 要显式搬过去，否则这一段日志没有 traceId
            chatExecutor.execute(TraceContext.wrap(() -> {
                tagTurn(userId, conversation.getId());
                try {
                    if (noCredits) {
                        runCreditExhaustedTurn(userId, conversation, model, start, emitter);
                    } else {
                        runTurn(userId, conversation, model, history, start, emitter,
                            Boolean.TRUE.equals(dto.webSearch()), dto.effort(), dto.context());
                    }
                } catch (Throwable ex) {
                    // 模型流之外的失败（落库、扣费、收尾）以前会逃出线程池，前端只看到断流
                    log.error("回合执行异常: conversation={} user={}", conversation.getId(), userId, ex);
                    failEmitter(emitter, ex);
                } finally {
                    // 无论成功、失败还是 HITL 暂停，回合结束都要还位
                    turnGuard.release(userId);
                }
            }));
            handedOff = true;
            return emitter;
        } finally {
            // 提交给线程池之前的任何异常（会话不存在、落库失败）都要立刻还位，
            // 否则这个用户会被自己的失败请求挡住 200 秒
            if (!handedOff) {
                turnGuard.release(userId);
            }
        }
    }

    @Override
    public SseEmitter resume(Long userId, String suspendId, boolean approved) {
        // take 是消费式的：取到即出表，一次确认只能用一次；过期/不存在统一报「已过期」
        AgentTurnRegistry.SuspendedTurn turn = turnRegistry.take(userId, suspendId);
        if (turn == null) {
            // 这条以前完全不留痕：服务端重启、卡片重复点、多实例路由错都会走到这里，
            // 而现象在前端只是「点了没反应」，只能靠这行日志区分是哪种
            log.warn("确认已过期: user={} suspendId={}", userId, suspendId);
            throw new BizException("确认已过期，请重新描述一次要修改的内容");
        }
        VhAgentConversation conversation = owned(userId, turn.conversationId());
        if (!turnGuard.tryAcquire(userId)) {
            log.warn("恢复回合被并发闸挡住: user={} conversation={}", userId, turn.conversationId());
            throw new BizException(429, "当前有多个对话正在进行，请稍后再试");
        }
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        long start = System.currentTimeMillis();
        metrics.turnStarted();
        log.info("恢复回合: conversation={} suspendId={} approved={}",
            turn.conversationId(), suspendId, approved);
        try {
            chatExecutor.execute(TraceContext.wrap(() -> {
                tagTurn(userId, conversation.getId());
                try {
                    runResumeTurn(userId, conversation, turn, approved, start, emitter);
                } catch (Throwable ex) {
                    log.error("恢复回合执行异常: conversation={} user={} suspendId={}",
                        conversation.getId(), userId, suspendId, ex);
                    failEmitter(emitter, ex);
                } finally {
                    turnGuard.release(userId);
                }
            }));
        } catch (RuntimeException ex) {
            turnGuard.release(userId);
            throw ex;
        }
        return emitter;
    }

    /**
     * 额度用尽的一轮：不起模型，用一张额度卡把话接住。
     *
     * <p>直接返回 409 只会让用户看到一句报错；卡片里写清余额与购买入口，
     * 用户才知道下一步做什么。
     */
    private void runCreditExhaustedTurn(Long userId, VhAgentConversation conversation,
                                        VhLlmModel model, long start, SseEmitter emitter) {
        ClientStream stream = new ClientStream(emitter, new TurnTrace());
        UiChannel ui = new UiChannel(stream);
        int balance = creditService.balance(userId);
        String text = "AI 额度已经用完了，这一轮没有真的调用模型。购买额度后我就能继续。";
        List<java.util.Map<String, Object>> commands = AgentBillingCardBuilder.credits(
            AgentA2ui.surfaceId("credits-exhausted"), "AI 额度不足", balance);

        stream.push("delta", java.util.Map.of("t", text));
        ui.defer(commands);
        metrics.turnFinished(LynvoraMetrics.OUTCOME_SUCCESS, model.getModelCode(),
            System.currentTimeMillis() - start, 0, 0, 0);

        VhAgentMessage assistant = new VhAgentMessage();
        assistant.setConversationId(conversation.getId());
        assistant.setUserId(userId);
        assistant.setSeq(nextSeq(conversation.getId()));
        assistant.setRole("assistant");
        assistant.setContent(text);
        assistant.setModelCode(model.getModelCode());
        assistant.setInputTokens(0);
        assistant.setOutputTokens(0);
        assistant.setCredits(0);
        assistant.setLatencyMs((int) (System.currentTimeMillis() - start));
        if (!ui.all().isEmpty()) {
            try {
                assistant.setUiPayload(objectMapper.writeValueAsString(
                    java.util.Map.of("commands", ui.all())));
            } catch (Exception ex) {
                log.warn("额度卡序列化失败：{}", ex.getMessage());
            }
        }
        messageMapper.insert(assistant);
        touchConversation(conversation.getId());

        ui.flush();
        stream.push("done", java.util.Map.of(
            "messageId", String.valueOf(assistant.getId()),
            "conversationId", String.valueOf(conversation.getId()),
            "modelCode", model.getModelCode(),
            "inputTokens", 0,
            "outputTokens", 0,
            "credits", 0,
            "balance", balance));
        stream.complete();
    }

    /** 一个回合的完整生命周期：订阅模型流 → HITL 暂停则挂起等确认 → 落库扣费。 */
    private void runTurn(Long userId, VhAgentConversation conversation, VhLlmModel configured,
                         List<Msg> history, long start, SseEmitter emitter,
                         boolean webSearch, String effort,
                         AgentChatDTO.PageContext page) {
        StringBuilder reply = new StringBuilder();
        StringBuilder thinking = new StringBuilder();
        int[] inputTokens = {0};
        int[] outputTokens = {0};
        ClientStream stream = new ClientStream(emitter, new TurnTrace());
        boolean[] streamCompleted = {false};

        // 本轮所有 A2UI 命令：卡片由工具决定（确认卡、岗位卡、模板卡），会话层不预设
        UiChannel ui = new UiChannel(stream);

        List<Msg> messages = new ArrayList<>(history);
        PageHint hint = pageContext(userId, page);

        LlmModelRouter router = new LlmModelRouter(catalog, factory, catalog.candidates());
        // 会员身份决定工具集里有没有「简历写入」这一组：非会员看不到这些工具，
        // 也就不会出现先弹确认卡、确认后才被告知做不了
        boolean member = membershipService.isActive(userId);
        // 工具按能力分组注册；联网搜索只在用户打开开关时才有这一组
        Toolkit toolkit = toolkitFactory.create(webSearch, member);
        // 当前用户、会话与简历锁定由 RuntimeContext 带进工具，工具本身保持无状态
        RuntimeContext ctx = RuntimeContext.builder()
            .userId(String.valueOf(userId))
            .sessionId(String.valueOf(conversation.getId()))
            .put(AgentTurnContext.class,
                new AgentTurnContext(userId, conversation.getId(), hint.lockedResumeId()))
            .build();
        ReActAgent agent = ReActAgent.builder()
            .name("lynvora")
            .sysPrompt(AgentSystemPrompt.build(hint.prompt(), webSearch, member))
            .model(router)
            .toolkit(toolkit)
            .permissionContext(toolkitFactory.permissions(toolkit))
            // 思考档位必须挂在 agent 上：模型路由拿到的 options 由 buildGenerateOptions()
            // 现取，构造函数里给不进去。恢复回合沿用同一个 agent 实例，档位自然一致。
            .generateOptions(generationOptions(effort))
            .build();

        // 权限 HITL：模型调用 ASK 工具时回合会在这里暂停，工具调用挂在 agent 状态里
        java.util.concurrent.atomic.AtomicReference<List<ToolUseBlock>> pendingCalls =
            new java.util.concurrent.atomic.AtomicReference<>(null);
        java.util.concurrent.atomic.AtomicReference<String> pendingReplyId =
            new java.util.concurrent.atomic.AtomicReference<>(null);
        boolean succeeded = true;
        try {
            // withSentry：模型流会切到 Reactor 的调度线程，不带上 scope 的话，
            // 工具异常与中途日志会丢掉 traceId / conversation 标签
            SentryReactorUtils.withSentry(agent.streamEvents(messages, ctx))
                .doOnNext(event -> handleAgentEvent(event, stream, ui, reply, thinking,
                    inputTokens, outputTokens, pendingCalls, pendingReplyId))
                // 标记要放在 takeUntilOther 之前：取消时下游也会 complete，但那不算自然结束
                .doOnComplete(() -> streamCompleted[0] = true)
                .takeUntilOther(stream.cancellation())
                .blockLast(java.time.Duration.ofSeconds(170));
        } catch (Exception ex) {
            succeeded = false;
            metrics.turnFailed(configured.getModelCode(), System.currentTimeMillis() - start);
            log.error("AI 回合失败：conversation={} cause={}", conversation.getId(),
                ex.getMessage(), ex);
            // 只报元数据：异常消息里可能带着模型输出或用户输入，结构化日志里不落
            Sentry.logger().error(
                "AI 回合失败：conversation=%s model=%s cause=%s elapsed=%dms",
                conversation.getId(), configured.getModelCode(),
                ex.getClass().getSimpleName(), System.currentTimeMillis() - start);
            stream.step("answer", "组织回答", "生成中断", "error");
            persistPartial(userId, conversation, reply, thinking, stream.trace());
            stream.error("模型暂时不可用，请稍后再试");
            stream.completeWithError(ex);
        }

        if (!succeeded) {
            return;
        }

        if (stream.gone() && !streamCompleted[0]) {
            // 用户停止生成或连接断开：上游已取消，没拿到最终 usage，不结算也不登记挂起
            persistPartial(userId, conversation, reply, thinking, stream.trace());
            return;
        }

        List<ToolUseBlock> pending = pendingCalls.get();
        if (pending != null && !pending.isEmpty()) {
            finishSuspended(userId, conversation, router, configured, start, stream,
                reply, thinking, inputTokens, outputTokens, pending, ui, agent, ctx);
            return;
        }

        finishTurn(userId, conversation, router, configured, start, stream,
            reply, thinking, inputTokens, outputTokens, ui, null);
    }

    /**
     * 页面上下文：告诉模型用户正停在哪份简历、哪个岗位。
     *
     * <p>只是线索，不是权限凭据：resumeId 先按登录人核一次归属，核不过就不注入；
     * 其余 ID 由工具执行时再校验。手机号、邮箱、照片不会出现在这里。
     *
     * <p>{@code lockedResumeId} 是投递页带来的强制约束：这条投递已经关联的简历，
     * 本轮所有写操作只能落在它上面，工具层会拒绝其他简历 ID。
     */
    private PageHint pageContext(Long userId, AgentChatDTO.PageContext page) {
        if (page == null) {
            return PageHint.empty();
        }
        List<String> lines = new ArrayList<>();
        Long lockedResumeId = null;
        String scene = switch (page.page() == null ? "" : page.page()) {
            case "resume-editor" -> "简历编辑器";
            case "resume-list" -> "我的简历";
            case "templates" -> "模板库";
            case "job-detail" -> "岗位详情";
            case "progress" -> "求职进展";
            default -> "";
        };
        if (!scene.isBlank()) {
            lines.add("当前页面：" + scene + "。");
        }
        if (page.resumeId() != null) {
            try {
                ResumeVO resume = resumeService.detail(userId, page.resumeId());
                int version = page.versionNo() != null ? page.versionNo() : resume.versionCount();
                lines.add("用户正在查看 resumeId=" + resume.id() + " 的《" + resume.title()
                    + "》，当前版本 v" + Math.max(version, 1)
                    + "；改写前先调用 get_resume 读取现状。");
            } catch (Exception ex) {
                log.debug("忽略无效的简历页面上下文：{}", ex.getMessage());
            }
        }
        if (page.templateId() != null) {
            lines.add("用户正在浏览 templateId=" + page.templateId()
                + " 的模板；新建或换模板前先调用 list_resume_templates 确认该模板可用。");
        }
        if (page.positionId() != null) {
            lines.add("用户正停在 positionId=" + page.positionId()
                + " 的岗位详情页；记录投递或定制简历时直接使用该 ID，需要岗位要求时先向用户确认或调用 search_jobs。");
        }
        if (page.applicationId() != null) {
            try {
                VhApplication app = applicationService.requireOwned(userId, page.applicationId());
                if (app.getResumeId() != null) {
                    try {
                        ResumeVO resume = resumeService.detail(userId, app.getResumeId());
                        lockedResumeId = resume.id();
                        lines.add("用户正在查看 applicationId=" + app.getId() + " 的投递记录，它已关联《"
                            + resume.title() + "》（resumeId=" + resume.id() + "）。"
                            + "这条投递只能修改这一份简历：不要 create_resume、duplicate_resume 或"
                            + "关联其他简历；改写前先调用 get_resume 读取现状。");
                    } catch (Exception ex) {
                        lines.add("用户正在查看 applicationId=" + app.getId()
                            + " 的投递记录；原关联的简历已不存在。需要简历时先新建或选择一份，再关联到这条投递。");
                    }
                } else {
                    lines.add("用户正在查看 applicationId=" + app.getId()
                        + " 的投递记录，目前还没有关联简历；需要简历时先新建或选择一份，再关联到这条投递，"
                        + "关联后只能修改这一份。");
                }
            } catch (Exception ex) {
                log.debug("忽略无效的投递页面上下文：{}", ex.getMessage());
            }
        }
        return new PageHint(lines.isEmpty() ? "" : String.join("\n", lines), lockedResumeId);
    }

    /** 页面线索与它带来的简历锁定；prompt 为空表示没有页面上下文 */
    private record PageHint(String prompt, Long lockedResumeId) {
        static PageHint empty() {
            return new PageHint("", null);
        }
    }

    /**
     * HITL 暂停收尾：登记挂起回合、推确认卡片、结算已产生的 tokens 并结束本次 SSE。
     * 用户在卡片上确认后，{@link #resume} 会拿同一个 agent 实例在原处继续。
     */
    private void finishSuspended(long userId, VhAgentConversation conversation,
                                 LlmModelRouter router, VhLlmModel configured, long start,
                                 ClientStream stream,
                                 StringBuilder reply, StringBuilder thinking,
                                 int[] inputTokens, int[] outputTokens,
                                 List<ToolUseBlock> pending,
                                 UiChannel ui,
                                 ReActAgent agent, RuntimeContext ctx) {
        // 实发模型可能被降级换过，恢复回合收尾要用同一个模型计价
        VhLlmModel actual = router != null && router.activeCallable() != null
            ? router.activeCallable().model() : configured;

        String suspendId = turnRegistry.put(new AgentTurnRegistry.SuspendedTurn(
            agent, ctx, pending, null, userId, conversation.getId(),
            reply.toString(), thinking.toString(), inputTokens[0], outputTokens[0],
            actual, Instant.now()));

        // 恢复回合会一次确认 pending 里的全部调用，卡片必须逐项列出，不能只显示第一项
        List<AgentToolPresentation.PendingAction> actions = pending.stream()
            .map(call -> presentation.pendingAction(userId, call))
            .toList();
        List<ProfileCardBuilder.ConfirmItem> items = actions.stream()
            .map(action -> new ProfileCardBuilder.ConfirmItem(action.tag(), action.summary()))
            .toList();
        List<String> tags = actions.stream()
            .map(AgentToolPresentation.PendingAction::tag).toList();

        List<java.util.Map<String, Object>> commands = ProfileCardBuilder.confirmAction(
            "action-" + suspendId, suspendId, presentation.confirmCopy(tags), items);
        // 确认卡要用户马上点，展示卡先给完：顺序是结论在前、动作在后
        ui.flush();
        ui.pushNow(commands);

        finishTurn(userId, conversation, router, configured, start, stream,
            reply, thinking, inputTokens, outputTokens, ui, suspendId);
    }

    /** 恢复被暂停的回合：带上用户的确认结果，同一个 agent 实例在原处继续推理与执行。 */
    private void runResumeTurn(long userId, VhAgentConversation conversation,
                               AgentTurnRegistry.SuspendedTurn turn, boolean approved,
                               long start, SseEmitter emitter) {
        StringBuilder reply = new StringBuilder();
        StringBuilder thinking = new StringBuilder();
        int[] inputTokens = {0};
        int[] outputTokens = {0};
        ClientStream stream = new ClientStream(emitter, new TurnTrace());
        boolean[] streamCompleted = {false};
        // 恢复回合的卡片另起一份：上一回合的卡片已经随上一条消息落库了
        UiChannel ui = new UiChannel(stream);
        // 恢复回合里模型也可能再调一个写工具：同样接住，允许再次挂起
        java.util.concurrent.atomic.AtomicReference<List<ToolUseBlock>> pendingCalls =
            new java.util.concurrent.atomic.AtomicReference<>(null);
        java.util.concurrent.atomic.AtomicReference<String> pendingReplyId =
            new java.util.concurrent.atomic.AtomicReference<>(null);

        try {
            List<ConfirmResult> confirmResults = new ArrayList<>();
            for (ToolUseBlock toolCall : turn.toolCalls()) {
                confirmResults.add(approved
                    ? new ConfirmResult(true, toolCall)
                    : new ConfirmResult(false, toolCall, null, "用户取消了这次修改"));
            }
            // 恢复载荷：ConfirmResult 挂在 metadata 上，agent 会对着 ASKING 的工具调用逐个核销
            Msg resumeMsg = UserMessage.builder()
                .metadata(java.util.Map.of(Msg.METADATA_CONFIRM_RESULTS, confirmResults))
                .build();
            SentryReactorUtils.withSentry(turn.agent().streamEvents(List.of(resumeMsg), turn.context()))
                .doOnNext(event -> handleAgentEvent(event, stream, ui, reply, thinking,
                    inputTokens, outputTokens, pendingCalls, pendingReplyId))
                .doOnComplete(() -> streamCompleted[0] = true)
                .takeUntilOther(stream.cancellation())
                .blockLast(java.time.Duration.ofSeconds(170));
        } catch (Exception ex) {
            metrics.turnFailed(
                turn.model() == null ? null : turn.model().getModelCode(),
                System.currentTimeMillis() - start);
            log.error("恢复回合失败：conversation={} cause={}", conversation.getId(),
                ex.getMessage(), ex);
            Sentry.logger().error(
                "AI 恢复回合失败：conversation=%s model=%s approved=%s cause=%s elapsed=%dms",
                conversation.getId(),
                turn.model() == null ? "unknown" : turn.model().getModelCode(),
                approved, ex.getClass().getSimpleName(), System.currentTimeMillis() - start);
            stream.step("answer", "执行已确认的操作", "执行中断", "error");
            persistPartial(userId, conversation, reply, thinking, stream.trace());
            stream.error("执行失败，请稍后再试");
            stream.completeWithError(ex);
            return;
        }

        if (stream.gone() && !streamCompleted[0]) {
            persistPartial(userId, conversation, reply, thinking, stream.trace());
            return;
        }

        List<ToolUseBlock> pending = pendingCalls.get();
        if (pending != null && !pending.isEmpty()) {
            finishSuspended(userId, conversation, null, turn.model(), start, stream,
                reply, thinking, inputTokens, outputTokens, pending, ui,
                turn.agent(), turn.context());
            return;
        }

        finishTurn(userId, conversation, null, turn.model(), start, stream,
            reply, thinking, inputTokens, outputTokens, ui, null);
    }

    /** 回合收尾：落库、按 usage 扣费、推 done。暂停回合与恢复回合共用。 */
    private void finishTurn(long userId, VhAgentConversation conversation, LlmModelRouter router,
                            VhLlmModel configured, long start, ClientStream stream,
                            StringBuilder reply, StringBuilder thinking,
                            int[] inputTokens, int[] outputTokens,
                            UiChannel ui, String suspendId) {
        // 实发模型可能被降级换过，计价要用真正调用的那个；恢复回合沿用暂停时登记的模型
        VhLlmModel model = router != null && router.activeCallable() != null
            ? router.activeCallable().model() : configured;
        int credits = CreditPricing.credits(model, inputTokens[0], outputTokens[0]);
        // consume 在 credits<=0 时不写流水、直接回当前余额：余额必须是真的，不能因为这轮没扣钱就报 0
        int balance = creditService.consume(userId, credits, "AI 会话：" + model.getModelCode());
        metrics.turnFinished(
            suspendId == null ? LynvoraMetrics.OUTCOME_SUCCESS : LynvoraMetrics.OUTCOME_SUSPENDED,
            model.getModelCode(), System.currentTimeMillis() - start,
            credits, inputTokens[0], outputTokens[0]);
        // 指标只有数字，日志要能回答「哪一轮、用了哪个模型、扣了多少」——
        // 线上问「为什么这一轮扣了 20 Credits」时，这行就是答案
        log.info("回合结束: conversation={} model={} in={} out={} credits={} balance={} latency={}ms{}",
            conversation.getId(), model.getModelCode(), inputTokens[0], outputTokens[0],
            credits, balance, System.currentTimeMillis() - start,
            suspendId == null ? "" : " suspended=" + suspendId);
        // 同一条信息进 Rustrak Logs：日志平台里能按 model / credits 聚合，排查计费争议不用捞容器日志
        Sentry.logger().info(
            "AI 回合完成：conversation=%s model=%s input=%d output=%d credits=%d balance=%d latency=%dms suspended=%s",
            conversation.getId(), model.getModelCode(), inputTokens[0], outputTokens[0],
            credits, balance, System.currentTimeMillis() - start, suspendId != null);

        VhAgentMessage assistant = new VhAgentMessage();
        assistant.setConversationId(conversation.getId());
        assistant.setUserId(userId);
        assistant.setSeq(nextSeq(conversation.getId()));
        assistant.setRole("assistant");
        assistant.setContent(reply.toString());
        assistant.setReasoning(thinking.toString());
        if (!ui.all().isEmpty()) {
            try {
                assistant.setUiPayload(objectMapper.writeValueAsString(
                    java.util.Map.of("commands", ui.all())));
            } catch (Exception ex) {
                log.warn("卡片序列化失败，历史回看不出这些卡：{}", ex.getMessage());
            }
        }
        writeTrace(assistant, stream.trace());
        assistant.setModelCode(model.getModelCode());
        assistant.setInputTokens(inputTokens[0]);
        assistant.setOutputTokens(outputTokens[0]);
        // 计价快照：售出价与成本按扣费这一刻的配置落库，后台改价后历史账不变
        assistant.setCreditInput(model.getCreditInput());
        assistant.setCreditOutput(model.getCreditOutput());
        assistant.setCostYuan(CreditPricing.costYuan(model, inputTokens[0], outputTokens[0]));
        assistant.setLatencyMs((int) (System.currentTimeMillis() - start));
        assistant.setCredits(credits);
        messageMapper.insert(assistant);
        touchConversation(conversation.getId());

        java.util.Map<String, Object> done = suspendId == null
            ? java.util.Map.of(
                "messageId", String.valueOf(assistant.getId()),
                "conversationId", String.valueOf(conversation.getId()),
                "modelCode", model.getModelCode(),
                "inputTokens", inputTokens[0],
                "outputTokens", outputTokens[0],
                "credits", credits,
                "balance", balance)
            : java.util.Map.of(
                "suspended", true,
                "suspendId", suspendId,
                "messageId", String.valueOf(assistant.getId()),
                "conversationId", String.valueOf(conversation.getId()),
                "modelCode", model.getModelCode(),
                "inputTokens", inputTokens[0],
                "outputTokens", outputTokens[0],
                "credits", credits,
                "balance", balance);
        // 展示卡最后给：用户先读完分析，再看到结论
        ui.flush();
        stream.push("done", done);
        stream.complete();
    }
    /** 中断或停止时落库已生成的内容；没有最终 usage，因此不写 tokens、不扣费 */
    private void persistPartial(Long userId, VhAgentConversation conversation,
                                StringBuilder reply, StringBuilder thinking, TurnTrace trace) {
        if (reply.isEmpty() && thinking.length() == 0) {
            return;
        }
        VhAgentMessage partial = new VhAgentMessage();
        partial.setConversationId(conversation.getId());
        partial.setUserId(userId);
        partial.setSeq(nextSeq(conversation.getId()));
        partial.setRole("assistant");
        partial.setContent(reply.toString());
        partial.setReasoning(thinking.toString());
        writeTrace(partial, trace);
        messageMapper.insert(partial);
        touchConversation(conversation.getId());
    }

    /**
     * 把本轮的检索步骤与来源写进消息：刷新后历史回看还能还原这两块。
     *
     * <p>序列化失败只记日志——这两块是锦上添花的展示信息，不能因为它把整条消息丢掉。
     */
    private void writeTrace(VhAgentMessage message, TurnTrace trace) {
        if (!trace.steps.isEmpty()) {
            try {
                message.setStepsPayload(objectMapper.writeValueAsString(trace.steps.values()));
            } catch (Exception ex) {
                log.warn("检索步骤序列化失败，历史回看会缺这一段：{}", ex.getMessage());
            }
        }
        if (!trace.sources.isEmpty()) {
            try {
                message.setSourcesPayload(objectMapper.writeValueAsString(
                    new ArrayList<>(trace.sources.values())));
            } catch (Exception ex) {
                log.warn("引用来源序列化失败，历史回看会缺来源面板：{}", ex.getMessage());
            }
        }
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    /**
     * AgentEvent → SSE。只关心五类：思考增量、正文增量、工具开始/结束、模型用量、HITL 暂停。
     *
     * <p>工具步骤按 name 作为 key，同一工具多次调用时后一条覆盖前一条的状态展示——
     * 用户看的是「这一步做了什么」，不是每次调用的流水账。
     *
     * <p>卡片与来源不在会话层决定：工具把 A2UI 命令和检索来源放在自己的结果元数据里，
     * 会话层只负责原样下发。哪个工具该出卡、卡上写什么，模型说了算。
     */
    private void handleAgentEvent(AgentEvent event, ClientStream stream, UiChannel ui,
                                  StringBuilder reply, StringBuilder thinking,
                                  int[] inputTokens, int[] outputTokens,
                                  java.util.concurrent.atomic.AtomicReference<List<ToolUseBlock>> pendingCalls,
                                  java.util.concurrent.atomic.AtomicReference<String> pendingReplyId) {
        // 客户端走了也要继续累计 usage 与正文：自然跑完的回合照常结算，推送由 ClientStream 自行丢弃
        if (event instanceof ThinkingBlockDeltaEvent delta && delta.getDelta() != null
            && !delta.getDelta().isEmpty()) {
            thinking.append(delta.getDelta());
            stream.push("reasoning", java.util.Map.of("t", delta.getDelta()));
        } else if (event instanceof TextBlockDeltaEvent delta && delta.getDelta() != null
            && !delta.getDelta().isEmpty()) {
            // 表现型工具（returnDirect）会再投一次它的收尾语。模型已经写过正文就别重复一遍；
            // 模型一个字没写时才用它兜底，避免出现只有卡片、没有任何说明的空回复。
            boolean closing = delta.getMetadata() != null
                && GenerateReason.TOOL_RETURN_DIRECT.name()
                    .equals(delta.getMetadata().get(AgentEvent.METADATA_GENERATE_REASON));
            if (!(closing && reply.length() > 0)) {
                reply.append(delta.getDelta());
                stream.push("delta", java.util.Map.of("t", delta.getDelta()));
            }
        } else if (event instanceof ToolCallStartEvent call) {
            stream.step("tool-" + call.getToolCallName(),
                presentation.label(call.getToolCallName()), "正在调用", "loading");
        } else if (event instanceof ToolResultEndEvent result) {
            java.util.Map<String, Object> metadata = result.getMetadata();
            boolean success = result.getState() == ToolResultState.SUCCESS;
            stream.step("tool-" + result.getToolCallName(), presentation.label(result.getToolCallName()),
                success ? "已完成"
                    : result.getState() == ToolResultState.DENIED ? "用户已取消"
                    : failureDetail(metadata),
                success ? "success" : "error");
            if (metadata != null) {
                ui.defer(maps(metadata.get(AgentToolResults.META_A2UI)));
                stream.sources(maps(metadata.get(AgentToolResults.META_SOURCES)));
            }
        } else if (event instanceof RequireUserConfirmEvent confirm) {
            // 权限 HITL 暂停点：记下 ASKING 的工具调用，流结束后由 finishSuspended 收尾
            if (pendingCalls != null) {
                pendingCalls.set(confirm.getToolCalls());
                pendingReplyId.set(confirm.getReplyId());
            }
        } else if (event instanceof ModelCallEndEvent call && call.getUsage() != null) {
            inputTokens[0] += call.getUsage().getInputTokens();
            outputTokens[0] += call.getUsage().getOutputTokens();
        }
    }

    /** 元数据里的列表型载荷（卡片命令、检索来源）统一转成有序 Map 列表 */
    private static List<java.util.Map<String, Object>> maps(Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            return List.of();
        }
        List<java.util.Map<String, Object>> rows = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof java.util.Map<?, ?> map) {
                java.util.Map<String, Object> row = new java.util.LinkedHashMap<>();
                map.forEach((key, value) -> row.put(String.valueOf(key), value));
                rows.add(row);
            }
        }
        return rows;
    }

    /** 失败步骤给一句人话：业务错误码决定是会员问题、额度问题还是参数问题 */
    private static String failureDetail(java.util.Map<String, Object> metadata) {
        if (metadata == null) {
            return "执行失败";
        }
        Object code = metadata.get(AgentToolResults.META_ERROR_CODE);
        Object message = metadata.get(AgentToolResults.META_MESSAGE);
        String text = message == null ? "" : String.valueOf(message).trim();
        if (code == null) {
            return text.isBlank() ? "执行失败" : text;
        }
        String label = switch (String.valueOf(code)) {
            case "membership_required", "AI_MEMBER_ONLY", "TEMPLATE_MEMBER_ONLY" -> "需要会员";
            case "QUOTA", "VERSION_QUOTA" -> "超出额度";
            case "INVALID_ARGUMENT" -> "参数不合法";
            case "NOT_FOUND" -> "目标不存在";
            case "CONFLICT" -> "与当前状态冲突";
            default -> "执行失败";
        };
        return text.isBlank() ? label : label + "：" + text;
    }

    /**
     * 一轮的检索痕迹：检索步骤与引用来源。
     *
     * <p>两样都要留两份去处——实时推给前端看，回合结束再落库，历史回看时才能还原。
     * 来源按 key 合并：一轮里搜好几次网页时，前几次的来源不能被后一次整体顶掉。
     */
    private static final class TurnTrace {

        private final java.util.LinkedHashMap<String, java.util.Map<String, Object>> steps =
            new java.util.LinkedHashMap<>();

        private final java.util.LinkedHashMap<String, java.util.Map<String, Object>> sources =
            new java.util.LinkedHashMap<>();
    }

    /**
     * 一次回合的 SSE 出口：断连与写失败折算成同一次取消。
     *
     * <p>只丢弃推送不够——上游模型流还在生成，既占着配额，也可能在断开后才拿到 usage。
     * 所以写失败时先置位（后续推送直接丢弃），再触发取消信号让 {@code takeUntilOther} 掐断上游。
     */
    private final class ClientStream {

        private final SseEmitter emitter;

        private final TurnTrace trace;

        private final AtomicBoolean gone = new AtomicBoolean(false);

        private final AtomicBoolean cancelled = new AtomicBoolean(false);

        private final Sinks.Empty<Void> cancel = Sinks.empty();

        ClientStream(SseEmitter emitter, TurnTrace trace) {
            this.emitter = emitter;
            this.trace = trace;
            emitter.onCompletion(this::disconnect);
            emitter.onError(t -> disconnect());
        }

        TurnTrace trace() {
            return trace;
        }

        boolean gone() {
            return gone.get();
        }

        reactor.core.publisher.Mono<Void> cancellation() {
            return cancel.asMono();
        }

        private void disconnect() {
            gone.set(true);
            if (cancelled.compareAndSet(false, true)) {
                cancel.tryEmitEmpty();
            }
        }

        private void send(String event, String json) throws Exception {
            emitter.send(SseEmitter.event().name(event).data(json));
        }

        void push(String event, Object payload) {
            if (gone.get()) {
                return;
            }
            try {
                send(event, objectMapper.writeValueAsString(payload));
            } catch (Exception ex) {
                disconnect();
                log.warn("SSE 推送失败，已取消上游生成：{}", ex.getMessage());
            }
        }

        /** 思考步骤：key 相同的后到事件覆盖前一条，前端按 key 更新状态即可 */
        void step(String key, String title, String description, String status) {
            java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
            payload.put("key", key);
            payload.put("title", title);
            payload.put("description", description);
            payload.put("status", status);
            trace.steps.put(key, payload);
            push("step", payload);
        }

        /**
         * 来源清单整表下发：前端 Sources 组件一次性替换，不做增量合并。
         *
         * <p>下发的永远是本轮合并后的全集——同一个 key（同一篇网页）只留一条，
         * 不同 key 的来源按先后顺序追加，第二次搜索不会顶掉第一次的结果。
         */
        void sources(List<java.util.Map<String, Object>> sources) {
            for (java.util.Map<String, Object> source : sources) {
                Object key = source.get("key");
                if (key != null) {
                    trace.sources.put(String.valueOf(key), source);
                }
            }
            push("sources", java.util.Map.of("items", new ArrayList<>(trace.sources.values())));
        }

        /** A2UI 命令整批下发：前端按顺序折叠成 surface，再交给 catalog 渲染 */
        void ui(java.util.List<java.util.Map<String, Object>> commands) {
            push("ui", java.util.Map.of("commands", commands));
        }

        void error(String message) {
            if (gone.get()) {
                return;
            }
            try {
                send("error", objectMapper.writeValueAsString(
                    java.util.Map.of("message", message)));
            } catch (Exception ignored) {
                // emitter 已死，错误本来就到不了对方
            }
        }

        void complete() {
            emitter.complete();
        }

        void completeWithError(Throwable error) {
            emitter.completeWithError(error);
        }
    }

    /**
     * 本轮 UI 命令的出口。
     *
     * <p>展示卡（岗位推荐这类结论卡）攒到回合末一次下发：用户先看到模型的分析，
     * 再看到结论卡，而不是卡片抢在正文前面糊一脸。
     *
     * <p>确认卡不走这里：用户点了确认就停在那儿等着，不立刻推会显得没反应，
     * 所以确认卡即时推，展示卡走延迟通道。
     */
    private static final class UiChannel {

        private final List<java.util.Map<String, Object>> all = new ArrayList<>();

        private final List<java.util.Map<String, Object>> deferred = new ArrayList<>();

        private final ClientStream stream;

        UiChannel(ClientStream stream) {
            this.stream = stream;
        }

        /** 展示卡：先攒着，回合末再给用户看 */
        void defer(List<java.util.Map<String, Object>> commands) {
            if (commands == null || commands.isEmpty()) {
                return;
            }
            all.addAll(commands);
            deferred.addAll(commands);
        }

        /** 确认卡：必须即时，用户要马上点 */
        void pushNow(List<java.util.Map<String, Object>> commands) {
            if (commands == null || commands.isEmpty()) {
                return;
            }
            all.addAll(commands);
            stream.ui(commands);
        }

        /** 回合末把攒着的展示卡推出去 */
        void flush() {
            if (deferred.isEmpty()) {
                return;
            }
            stream.ui(deferred);
            deferred.clear();
        }

        List<java.util.Map<String, Object>> all() {
            return all;
        }
    }

    /**
     * 思考等级 → 上游参数。
     *
     * <p>DeepSeek 的 {@code reasoning_effort} 只有 low / high / max 三档，加上
     * {@code thinking_budget}（思考 token 上限）才能凑出四档体感：档位越高，允许想得越久。
     * 具体数值是实测出来的（max + 16k 比 high 的思考链长约一倍），不足以影响正常短的问答。
     *
     * <p>档位挂在 {@code ReActAgent.builder().generateOptions(...)} 上（见 {@code runTurn}）：
     * 不传就等于全部走默认，前端那个「低/中/高/超高」开关会变成纯 UI 状态。
     */
    static GenerateOptions generationOptions(String effort) {
        String level = effort == null ? "" : effort.trim().toLowerCase(java.util.Locale.ROOT);
        return switch (level) {
            case "low" -> GenerateOptions.builder()
                .reasoningEffort("low").thinkingBudget(1024).build();
            case "high" -> GenerateOptions.builder()
                .reasoningEffort("max").thinkingBudget(8192).build();
            case "ultra" -> GenerateOptions.builder()
                .reasoningEffort("max").thinkingBudget(16384).build();
            default -> GenerateOptions.builder()
                .reasoningEffort("high").thinkingBudget(4096).build();
        };
    }

    /**
     * 给整轮挂上会话与用户标签：本轮里任何 ERROR（模型、工具、落库）都带得上。
     *
     * <p>scope 由 {@link TraceContext} 在提交时 fork，任务结束自动还原，不会串到复用线程的下一个任务。
     */
    private static void tagTurn(Long userId, Long conversationId) {
        Sentry.configureScope(scope -> {
            scope.setTag("agent.conversation_id", String.valueOf(conversationId));
            User user = new User();
            user.setId(String.valueOf(userId));
            scope.setUser(user);
        });
    }

    /** 兜底结束 SSE：emitter 可能已完成或超时，重复结束只忽略，不再往线程池外抛 */
    private static void failEmitter(SseEmitter emitter, Throwable error) {
        try {
            emitter.completeWithError(error);
        } catch (RuntimeException ignored) {
            // 已结束的 emitter 再结束会抛，这里只关心别把线程池任务带崩
        }
    }

    /** 组装喂给模型的消息：最近 HISTORY_LIMIT 条（含刚落库的本条输入），按 seq 升序 */
    private List<Msg> historyOf(Long conversationId) {
        List<VhAgentMessage> recent = messageMapper.selectList(Wrappers.<VhAgentMessage>lambdaQuery()
            .eq(VhAgentMessage::getConversationId, conversationId)
            .orderByDesc(VhAgentMessage::getSeq)
            .last("LIMIT " + HISTORY_LIMIT));
        List<Msg> messages = new ArrayList<>();
        for (int i = recent.size() - 1; i >= 0; i--) {
            VhAgentMessage row = recent.get(i);
            MsgRole role = "assistant".equals(row.getRole()) ? MsgRole.ASSISTANT : MsgRole.USER;
            messages.add(Msg.builder().role(role).textContent(row.getContent()).build());
        }
        return messages;
    }

    private VhAgentConversation insertConversation(Long userId, String firstMessage, Long modelId) {
        return conversationMapper.selectById(create(userId, firstMessage, modelId).id());
    }

    private VhAgentConversation owned(Long userId, Long conversationId) {
        VhAgentConversation row = conversationId == null ? null : conversationMapper.selectById(conversationId);
        if (row == null || !row.getUserId().equals(userId) || Integer.valueOf(1).equals(row.getDeleted())) {
            throw BizException.notFound("会话不存在");
        }
        return row;
    }

    private int nextSeq(Long conversationId) {
        VhAgentMessage last = messageMapper.selectOne(Wrappers.<VhAgentMessage>lambdaQuery()
            .eq(VhAgentMessage::getConversationId, conversationId)
            .orderByDesc(VhAgentMessage::getSeq)
            .last("LIMIT 1"));
        return last == null ? 1 : last.getSeq() + 1;
    }

    private void touchConversation(Long conversationId) {
        conversationMapper.update(null, Wrappers.<VhAgentConversation>lambdaUpdate()
            .eq(VhAgentConversation::getId, conversationId)
            .set(VhAgentConversation::getLastMessageAt, new Date()));
    }

    private String normalizeTitle(String title) {
        if (title == null || title.isBlank()) {
            return "新会话";
        }
        String trimmed = title.trim();
        return trimmed.length() <= TITLE_MAX_CHARS ? trimmed : trimmed.substring(0, TITLE_MAX_CHARS);
    }

    @PreDestroy
    private void shutdown() {
        chatExecutor.shutdownNow();
    }
}
