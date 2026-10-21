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
import com.virtheart.lynvora.entity.VhAgentConversation;
import com.virtheart.lynvora.entity.VhAgentMessage;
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
import com.virtheart.lynvora.service.ResumeQuotaService;
import com.virtheart.lynvora.service.ResumeService;
import com.virtheart.lynvora.service.ResumeTemplateService;
import com.virtheart.lynvora.service.UserProfileService;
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
import io.agentscope.core.message.ToolResultState;
import io.agentscope.core.message.ToolUseBlock;
import io.agentscope.core.message.UserMessage;
import io.agentscope.core.permission.PermissionBehavior;
import io.agentscope.core.permission.PermissionContextState;
import io.agentscope.core.permission.PermissionMode;
import io.agentscope.core.permission.PermissionRule;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.core.model.ToolSchema;
import com.virtheart.lynvora.service.impl.AgentRetrievalService.JobHit;
import com.virtheart.lynvora.service.impl.AgentRetrievalService.Source;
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

/**
 * 会话实现：模型解析、上下文组装、流式转发与扣费都在这层完成。
 *
 * <p>调用链：{@link LlmModelRouter}（AgentScope Model 抽象，多候选降级）→
 * {@code Flux<ChatResponse>} → 增量经 SSE 推给前端 → 回合结束按 usage 扣 Credits。
 * 响应块分两类下发：{@code thinking} 块走 reasoning 事件（前端折叠成「思考过程」），
 * {@code text} 块走 delta 事件（正文）。两者都落库，但思考链不进正文、也不单独计费——
 * DeepSeek 的计费口径本就把它并入输出 tokens，由 usage 统一体现。
 *
 * <p>流式过程中不扣费：中断/异常的回合不收费。部分输出会落库（无 tokens/扣费），
 * 用户至少能看到模型已经说了什么，账目上也不吃亏。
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

    /** 只读工具：显式放行，避免 AgentScope 默认把查询也拦成 ASK */
    private static final List<String> READ_TOOLS = List.of(
        "list_applications", "get_profile",
        "list_resumes", "get_resume", "list_resume_versions", "list_resume_templates",
        "search_jobs");

    /** 写工具：执行前暂停回合，等用户在卡片上确认 */
    private static final List<String> ASK_TOOLS = List.of(
        "update_profile", "add_application_event",
        "create_resume", "update_resume_section", "update_resume_data", "set_resume_template",
        "save_resume_version", "rollback_resume", "import_resume_profile",
        "duplicate_resume", "delete_resume",
        "create_application", "link_application_resume");

    private final VhAgentConversationMapper conversationMapper;

    private final VhAgentMessageMapper messageMapper;

    private final AgentCreditService creditService;

    private final LlmModelService llmModelService;

    private final LlmModelCatalog catalog;

    private final LlmModelFactory factory;

    private final AgentRetrievalService retrieval;

    private final ApplicationService applicationService;

    private final ResumeService resumeService;

    private final ResumeTemplateService templateService;

    private final ResumeQuotaService quotaService;

    private final MembershipService membershipService;

    private final AgentTurnRegistry turnRegistry;

    private final AgentTurnGuard turnGuard;

    private final UserProfileService userProfileService;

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
        // 余额预检：账面允许负（充值冲抵），但余额为 0 时不再起新回合
        if (creditService.balance(userId) <= 0) {
            throw new BizException(409, "AI 额度不足，请充值后使用");
        }
        // 并发闸：并发回合各自都能通过上面的预检，不限制就能把余额刷成大额负数。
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
            chatExecutor.execute(() -> {
                try {
                    runTurn(userId, conversation, model, history, start, emitter,
                        Boolean.TRUE.equals(dto.webSearch()), content, dto.effort(), dto.context());
                } finally {
                    // 无论成功、失败还是 HITL 暂停，回合结束都要还位
                    turnGuard.release(userId);
                }
            });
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
            throw new BizException("确认已过期，请重新描述一次要修改的内容");
        }
        VhAgentConversation conversation = owned(userId, turn.conversationId());
        if (!turnGuard.tryAcquire(userId)) {
            throw new BizException(429, "当前有多个对话正在进行，请稍后再试");
        }
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        long start = System.currentTimeMillis();
        metrics.turnStarted();
        try {
            chatExecutor.execute(() -> {
                try {
                    runResumeTurn(userId, conversation, turn, approved, start, emitter);
                } finally {
                    turnGuard.release(userId);
                }
            });
        } catch (RuntimeException ex) {
            turnGuard.release(userId);
            throw ex;
        }
        return emitter;
    }

    /** 一个回合的完整生命周期：检索 → 订阅模型流 → HITL 暂停则挂起等确认 → 落库扣费。 */
    private void runTurn(Long userId, VhAgentConversation conversation, VhLlmModel configured,
                         List<Msg> history, long start, SseEmitter emitter,
                         boolean webSearch, String question, String effort,
                         AgentChatDTO.PageContext page) {
        StringBuilder reply = new StringBuilder();
        StringBuilder thinking = new StringBuilder();
        int[] inputTokens = {0};
        int[] outputTokens = {0};
        // 客户端断开后 send 会抛：置位后停止推送，但回合继续跑完（账要记全）
        AtomicBoolean clientGone = new AtomicBoolean(false);
        emitter.onCompletion(() -> clientGone.set(true));
        emitter.onError(t -> clientGone.set(true));

        // 检索阶段：把「查了什么、命中多少」先推给前端，思考链面板据此长出来
        List<Source> sources = new ArrayList<>();
        String context = "";
        List<JobHit> jobs = List.of();
        // 本轮所有 A2UI 命令：卡片可能来自检索，也可能来自工具（确认卡/补全卡）
        List<java.util.Map<String, Object>> uiCommands = new ArrayList<>();
        // 「理解问题」无论是否联网都推：单步链太空，这句是用户能看懂的第一步
        List<String> keywords = retrieval.keywords(question);
        pushStep(emitter, clientGone, "intent", "理解问题",
            keywords.isEmpty() ? "没有明确的检索条件" : "检索词：" + String.join(" / ", keywords),
            "success");
        if (webSearch) {
            Retrieved retrieved = retrieve(emitter, clientGone, keywords, question, sources);
            context = retrieved.context();
            jobs = retrieved.jobs();
            pushSources(emitter, clientGone, sources);
            // 命中岗位时额外推一张 A2UI 卡片：正文负责解释，卡片负责“看得见、点得动”
            if (!jobs.isEmpty()) {
                java.util.List<java.util.Map<String, Object>> commands =
                    AgentJobCardBuilder.compose(jobs, "jobs");
                uiCommands.addAll(commands);
                pushUi(emitter, clientGone, commands);
            }
        }
        pushStep(emitter, clientGone, "answer", "组织回答",
            sources.isEmpty() ? "直接生成" : "基于 " + sources.size() + " 条来源", "loading");

        List<Msg> messages = new ArrayList<>(history);

        LlmModelRouter router = new LlmModelRouter(catalog, factory, catalog.candidates());
        // 工具按回合注册：userId 绑定在实例上，模型换不动人。
        // cardSink 让 get_profile 能把补全卡推进本轮 SSE，同时记进 uiCommands 供历史回看
        java.util.function.Consumer<List<java.util.Map<String, Object>>> cardSink = commands -> {
            uiCommands.addAll(commands);
            pushUi(emitter, clientGone, commands);
        };
        Toolkit toolkit = new Toolkit();
        toolkit.registerTool(new AgentApplicationTools(applicationService, userId));
        toolkit.registerTool(new AgentProfileTools(userProfileService, userId, cardSink));
        toolkit.registerTool(new AgentResumeTools(resumeService, templateService, quotaService,
            membershipService, applicationService, retrieval, userId, conversation.getId(), cardSink));
        RuntimeContext ctx = RuntimeContext.builder()
            .userId(String.valueOf(userId))
            .sessionId(String.valueOf(conversation.getId()))
            .build();
        ReActAgent agent = ReActAgent.builder()
            .name("lynvora")
            .sysPrompt(AgentSystemPrompt.build(context, pageContext(userId, page)))
            .model(router)
            .toolkit(toolkit)
            .permissionContext(permissionContext())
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
            agent.streamEvents(messages, ctx)
                .doOnNext(event -> handleAgentEvent(event, emitter, clientGone, reply, thinking,
                    inputTokens, outputTokens, pendingCalls, pendingReplyId))
                .blockLast(java.time.Duration.ofSeconds(170));
        } catch (Exception ex) {
            succeeded = false;
            metrics.turnFailed(configured.getModelCode(), System.currentTimeMillis() - start);
            log.error("AI 回合失败：conversation={} cause={}", conversation.getId(),
                ex.getMessage(), ex);
            pushStep(emitter, clientGone, "answer", "组织回答", "生成中断", "error");
            // 部分输出也落库（不计费）：用户至少看得到模型已经说了什么；空响应不落
            if (!reply.isEmpty() || thinking.length() > 0) {
                VhAgentMessage partial = new VhAgentMessage();
                partial.setConversationId(conversation.getId());
                partial.setUserId(userId);
                partial.setSeq(nextSeq(conversation.getId()));
                partial.setRole("assistant");
                partial.setContent(reply.toString());
                partial.setReasoning(thinking.toString());
                messageMapper.insert(partial);
                touchConversation(conversation.getId());
            }
            try {
                if (!clientGone.get()) {
                    send(emitter, "error", objectMapper.writeValueAsString(
                        java.util.Map.of("message", "模型暂时不可用，请稍后再试")));
                }
            } catch (Exception ignored) {
                // emitter 已死，错误本来就到不了对方
            }
            emitter.completeWithError(ex);
        }

        if (!succeeded) {
            return;
        }

        List<ToolUseBlock> pending = pendingCalls.get();
        if (pending != null && !pending.isEmpty()) {
            finishSuspended(userId, conversation, router, configured, start, emitter, clientGone,
                reply, thinking, inputTokens, outputTokens, pending, uiCommands, agent, ctx);
            return;
        }

        finishTurn(userId, conversation, router, configured, start, emitter, clientGone,
            reply, thinking, inputTokens, outputTokens, uiCommands, null);
    }

    /**
     * 页面上下文：告诉模型用户正停在哪份简历、哪个岗位。
     *
     * <p>只是线索，不是权限凭据：resumeId 先按登录人核一次归属，核不过就不注入；
     * 其余 ID 由工具执行时再校验。手机号、邮箱、照片不会出现在这里。
     */
    private String pageContext(Long userId, AgentChatDTO.PageContext page) {
        if (page == null) {
            return "";
        }
        List<String> lines = new ArrayList<>();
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
            lines.add("用户正在查看 applicationId=" + page.applicationId()
                + " 的投递记录；关联或调整这条投递前先调用 list_applications 核对。");
        }
        return lines.isEmpty() ? "" : String.join("\n", lines);
    }

    /**
     * 权限配置：读工具直接放行，写工具需要用户确认（ASK）。
     *
     * <p>AgentScope 的默认行为是「没有规则 = 全部 ASK」，会把查询工具也拦下来，
     * 所以读工具必须显式给 ALLOW 规则。规则不填 ruleContent 即对整个工具生效。
     */
    private PermissionContextState permissionContext() {
        var builder = PermissionContextState.builder().mode(PermissionMode.DEFAULT);
        for (String name : READ_TOOLS) {
            builder.addAllowRule(name,
                new PermissionRule(name, null, PermissionBehavior.ALLOW, "system"));
        }
        for (String name : ASK_TOOLS) {
            builder.addAskRule(name,
                new PermissionRule(name, null, PermissionBehavior.ASK, "system"));
        }
        return builder.build();
    }

    /**
     * HITL 暂停收尾：登记挂起回合、推确认卡片、结算已产生的 tokens 并结束本次 SSE。
     * 用户在卡片上确认后，{@link #resume} 会拿同一个 agent 实例在原处继续。
     */
    private void finishSuspended(long userId, VhAgentConversation conversation,
                                 LlmModelRouter router, VhLlmModel configured, long start,
                                 SseEmitter emitter, AtomicBoolean clientGone,
                                 StringBuilder reply, StringBuilder thinking,
                                 int[] inputTokens, int[] outputTokens,
                                 List<ToolUseBlock> pending,
                                 List<java.util.Map<String, Object>> uiCommands,
                                 ReActAgent agent, RuntimeContext ctx) {
        ToolUseBlock call = pending.get(0);
        java.util.Map<String, Object> input = call.getInput() == null ? java.util.Map.of() : call.getInput();
        // 实发模型可能被降级换过，恢复回合收尾要用同一个模型计价
        VhLlmModel actual = router != null && router.activeCallable() != null
            ? router.activeCallable().model() : configured;

        String suspendId = turnRegistry.put(new AgentTurnRegistry.SuspendedTurn(
            agent, ctx, pending, null, userId, conversation.getId(),
            reply.toString(), thinking.toString(), inputTokens[0], outputTokens[0],
            actual, Instant.now()));

        String kindLabel;
        String summary;
        switch (call.getName()) {
            case "update_profile" -> {
                kindLabel = "个人信息";
                summary = fallback(text(input.get("summary")), "更新" + text(input.get("section")));
            }
            case "add_application_event" -> {
                kindLabel = "投递进展";
                String stage = text(input.get("stage"));
                String step = text(input.get("step"));
                String at = text(input.get("at"));
                summary = "新增 " + (stage == null ? "进展" : stage)
                    + (step == null ? "" : "（" + step + "）")
                    + (at == null ? "" : " · " + at);
            }
            case "create_resume" -> {
                kindLabel = "新建简历";
                String title = text(input.get("title"));
                summary = title == null || title.isBlank()
                    ? "按选定模板新建一份简历" : "新建《" + title + "》";
                if (Boolean.TRUE.equals(input.get("fill_from_profile"))) {
                    summary += "，并从个人信息填充";
                }
                if (!isBlank(text(input.get("application_id")))) {
                    summary += "，关联到当前投递";
                }
            }
            case "update_resume_section" -> {
                kindLabel = "修改简历";
                summary = resumeLabel(userId, input.get("resume_id")) + "："
                    + fallback(text(input.get("summary")), "修改" + text(input.get("section")));
            }
            case "update_resume_data" -> {
                kindLabel = "重写简历";
                summary = resumeLabel(userId, input.get("resume_id")) + "："
                    + fallback(text(input.get("summary")), "按新内容整体重写");
            }
            case "set_resume_template" -> {
                kindLabel = "更换模板";
                summary = resumeLabel(userId, input.get("resume_id"))
                    + " 更换模板，正文不变，会生成一条新版本";
            }
            case "save_resume_version" -> {
                kindLabel = "保存版本";
                summary = resumeLabel(userId, input.get("resume_id")) + " 保存当前草稿为新版本";
                String note = text(input.get("summary"));
                if (!isBlank(note)) {
                    summary += "：" + note;
                }
            }
            case "rollback_resume" -> {
                kindLabel = "回退版本";
                summary = resumeLabel(userId, input.get("resume_id")) + " 回退到 v"
                    + text(input.get("version_no")) + "；会生成一条回退版本，原历史保留";
            }
            case "import_resume_profile" -> {
                kindLabel = "导入个人信息";
                summary = resumeLabel(userId, input.get("resume_id")) + " 导入个人信息："
                    + fallback(text(input.get("sections")), "all");
            }
            case "duplicate_resume" -> {
                kindLabel = "复制简历";
                String title = text(input.get("title"));
                summary = "复制" + resumeLabel(userId, input.get("resume_id"))
                    + (isBlank(title) ? "，占用一个简历名额" : "为《" + title + "》，占用一个简历名额");
            }
            case "delete_resume" -> {
                kindLabel = "删除简历";
                summary = "删除" + resumeLabel(userId, input.get("resume_id"))
                    + " 及其全部版本，确认后不可恢复；已关联的投递保留标题快照";
            }
            case "create_application" -> {
                kindLabel = "记录投递";
                summary = "把岗位 #" + fallback(text(input.get("position_id")), "?")
                    + " 加入求职进展，首条事件记为「已投递」";
            }
            case "link_application_resume" -> {
                kindLabel = "关联简历";
                String versionNo = text(input.get("version_no"));
                summary = "把" + resumeLabel(userId, input.get("resume_id")) + " 关联到投递 #"
                    + fallback(text(input.get("application_id")), "?")
                    + (isBlank(versionNo) ? " 的最新版本" : " 的 v" + versionNo);
            }
            default -> {
                kindLabel = toolLabel(call.getName());
                summary = call.getName();
            }
        }

        List<java.util.Map<String, Object>> commands = ProfileCardBuilder.confirmAction(
            "action-" + suspendId, suspendId, kindLabel, summary);
        uiCommands.addAll(commands);
        pushUi(emitter, clientGone, commands);

        finishTurn(userId, conversation, router, configured, start, emitter, clientGone,
            reply, thinking, inputTokens, outputTokens, uiCommands, suspendId);
    }

    /** 恢复被暂停的回合：带上用户的确认结果，同一个 agent 实例在原处继续推理与执行。 */
    private void runResumeTurn(long userId, VhAgentConversation conversation,
                               AgentTurnRegistry.SuspendedTurn turn, boolean approved,
                               long start, SseEmitter emitter) {
        StringBuilder reply = new StringBuilder();
        StringBuilder thinking = new StringBuilder();
        int[] inputTokens = {0};
        int[] outputTokens = {0};
        AtomicBoolean clientGone = new AtomicBoolean(false);
        emitter.onCompletion(() -> clientGone.set(true));
        emitter.onError(t -> clientGone.set(true));
        List<java.util.Map<String, Object>> uiCommands = new ArrayList<>();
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
            pushStep(emitter, clientGone, "answer", approved ? "执行已确认的操作" : "已取消",
                approved ? "正在执行" : "好的，不再修改", approved ? "loading" : "success");
            turn.agent().streamEvents(List.of(resumeMsg), turn.context())
                .doOnNext(event -> handleAgentEvent(event, emitter, clientGone, reply, thinking,
                    inputTokens, outputTokens, pendingCalls, pendingReplyId))
                .blockLast(java.time.Duration.ofSeconds(170));
        } catch (Exception ex) {
            metrics.turnFailed(
                turn.model() == null ? null : turn.model().getModelCode(),
                System.currentTimeMillis() - start);
            log.error("恢复回合失败：conversation={} cause={}", conversation.getId(),
                ex.getMessage(), ex);
            pushStep(emitter, clientGone, "answer", "执行已确认的操作", "执行中断", "error");
            if (!reply.isEmpty() || thinking.length() > 0) {
                VhAgentMessage partial = new VhAgentMessage();
                partial.setConversationId(conversation.getId());
                partial.setUserId(userId);
                partial.setSeq(nextSeq(conversation.getId()));
                partial.setRole("assistant");
                partial.setContent(reply.toString());
                partial.setReasoning(thinking.toString());
                messageMapper.insert(partial);
                touchConversation(conversation.getId());
            }
            try {
                if (!clientGone.get()) {
                    send(emitter, "error", objectMapper.writeValueAsString(
                        java.util.Map.of("message", "执行失败，请稍后再试")));
                }
            } catch (Exception ignored) {
                // emitter 已死
            }
            emitter.completeWithError(ex);
            return;
        }

        List<ToolUseBlock> pending = pendingCalls.get();
        if (pending != null && !pending.isEmpty()) {
            finishSuspended(userId, conversation, null, turn.model(), start, emitter, clientGone,
                reply, thinking, inputTokens, outputTokens, pending, uiCommands,
                turn.agent(), turn.context());
            return;
        }

        finishTurn(userId, conversation, null, turn.model(), start, emitter, clientGone,
            reply, thinking, inputTokens, outputTokens, uiCommands, null);
    }

    /** 回合收尾：落库、按 usage 扣费、推 done。暂停回合与恢复回合共用。 */
    private void finishTurn(long userId, VhAgentConversation conversation, LlmModelRouter router,
                            VhLlmModel configured, long start, SseEmitter emitter,
                            AtomicBoolean clientGone, StringBuilder reply, StringBuilder thinking,
                            int[] inputTokens, int[] outputTokens,
                            List<java.util.Map<String, Object>> uiCommands, String suspendId) {
        // 实发模型可能被降级换过，计价要用真正调用的那个；恢复回合沿用暂停时登记的模型
        VhLlmModel model = router != null && router.activeCallable() != null
            ? router.activeCallable().model() : configured;
        int credits = CreditPricing.credits(model, inputTokens[0], outputTokens[0]);
        int balance = credits > 0
            ? creditService.consume(userId, credits, "AI 会话：" + model.getModelCode())
            : 0;
        metrics.turnFinished(
            suspendId == null ? LynvoraMetrics.OUTCOME_SUCCESS : LynvoraMetrics.OUTCOME_SUSPENDED,
            model.getModelCode(), System.currentTimeMillis() - start,
            credits, inputTokens[0], outputTokens[0]);

        VhAgentMessage assistant = new VhAgentMessage();
        assistant.setConversationId(conversation.getId());
        assistant.setUserId(userId);
        assistant.setSeq(nextSeq(conversation.getId()));
        assistant.setRole("assistant");
        assistant.setContent(reply.toString());
        assistant.setReasoning(thinking.toString());
        if (!uiCommands.isEmpty()) {
            try {
                assistant.setUiPayload(objectMapper.writeValueAsString(
                    java.util.Map.of("commands", uiCommands)));
            } catch (Exception ex) {
                log.warn("卡片序列化失败，历史回看不出这些卡：{}", ex.getMessage());
            }
        }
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
        // 收尾步骤：暂停回合显示等待确认，正常回合显示已完成
        if (suspendId == null) {
            pushStep(emitter, clientGone, "answer", "组织回答", "已完成", "success");
        } else {
            pushStep(emitter, clientGone, "answer", "等待确认", "请在上方卡片确认或取消", "loading");
        }

        try {
            if (!clientGone.get()) {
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
                        "conversationId", String.valueOf(conversation.getId()),
                        "modelCode", model.getModelCode(),
                        "credits", credits,
                        "balance", balance);
                send(emitter, "done", objectMapper.writeValueAsString(done));
            }
        } catch (Exception ex) {
            log.warn("SSE done 推送失败：{}", ex.getMessage());
        }
        emitter.complete();
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String fallback(String value, String fallback) {
        return isBlank(value) ? fallback : value;
    }

    private static Long parseId(Object value) {
        String raw = text(value);
        if (isBlank(raw)) {
            return null;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /** 确认卡上用简历标题而不是裸 ID；查不到（已删除/不属于本人）就退回 ID */
    private String resumeLabel(Long userId, Object rawId) {
        Long id = parseId(rawId);
        if (id == null) {
            return "这份简历";
        }
        try {
            String title = resumeService.detail(userId, id).title();
            return isBlank(title) ? "简历 #" + id : "《" + title + "》";
        } catch (Exception ex) {
            return "简历 #" + id;
        }
    }

    /**
     * AgentEvent → SSE。只关心五类：思考增量、正文增量、工具开始/结束、模型用量、HITL 暂停。
     *
     * <p>工具步骤按 name 作为 key，同一工具多次调用时后一条覆盖前一条的状态展示——
     * 用户看的是「这一步做了什么」，不是每次调用的流水账。
     */
    private void handleAgentEvent(AgentEvent event, SseEmitter emitter, AtomicBoolean clientGone,
                                  StringBuilder reply, StringBuilder thinking,
                                  int[] inputTokens, int[] outputTokens,
                                  java.util.concurrent.atomic.AtomicReference<List<ToolUseBlock>> pendingCalls,
                                  java.util.concurrent.atomic.AtomicReference<String> pendingReplyId) {
        if (clientGone.get()) {
            return;
        }
        if (event instanceof ThinkingBlockDeltaEvent delta && delta.getDelta() != null
            && !delta.getDelta().isEmpty()) {
            thinking.append(delta.getDelta());
            push(emitter, clientGone, "reasoning", java.util.Map.of("t", delta.getDelta()));
        } else if (event instanceof TextBlockDeltaEvent delta && delta.getDelta() != null
            && !delta.getDelta().isEmpty()) {
            reply.append(delta.getDelta());
            push(emitter, clientGone, "delta", java.util.Map.of("t", delta.getDelta()));
        } else if (event instanceof ToolCallStartEvent call) {
            pushStep(emitter, clientGone, "tool-" + call.getToolCallName(),
                toolLabel(call.getToolCallName()), "正在调用", "loading");
        } else if (event instanceof ToolResultEndEvent result) {
            boolean success = result.getState() == ToolResultState.SUCCESS;
            pushStep(emitter, clientGone, "tool-" + result.getToolCallName(),
                toolLabel(result.getToolCallName()),
                success ? "已完成" : result.getState() == ToolResultState.DENIED ? "用户已取消" : "执行失败",
                success ? "success" : "error");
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

    /** 工具名 → 用户看得懂的一步。没登记的直接显示原名，方便排查 */
    private static String toolLabel(String name) {
        if (name == null) {
            return "调用工具";
        }
        return switch (name) {
            case "list_applications" -> "查询投递记录";
            case "add_application_event" -> "更新投递进展";
            case "get_profile" -> "读取个人信息";
            case "update_profile" -> "更新个人信息";
            case "list_resumes" -> "查询我的简历";
            case "get_resume" -> "读取简历内容";
            case "list_resume_versions" -> "查询简历版本";
            case "list_resume_templates" -> "查询简历模板";
            case "search_jobs" -> "检索岗位";
            case "create_resume" -> "新建简历";
            case "update_resume_section" -> "修改简历章节";
            case "update_resume_data" -> "重写简历内容";
            case "set_resume_template" -> "更换简历模板";
            case "save_resume_version" -> "保存简历版本";
            case "rollback_resume" -> "回退简历版本";
            case "import_resume_profile" -> "导入个人信息";
            case "duplicate_resume" -> "复制简历";
            case "delete_resume" -> "删除简历";
            case "create_application" -> "加入求职进展";
            case "link_application_resume" -> "关联简历到投递";
            default -> "调用 " + name;
        };
    }

    /**
     * 检索一轮：站内岗位库 + 联网公开信息，返回拼进系统提示的上下文。
     *
     * <p>检索是增强项不是前置条件：任何一步失败都只让来源少几条，回答照常生成。
     * 每步都推 step 事件，前端 ThoughtChain 就是靠这些事件长出来的。
     */
    private Retrieved retrieve(SseEmitter emitter, AtomicBoolean clientGone, List<String> keywords,
                               String question, List<Source> sources) {
        String kwText = keywords.isEmpty() ? "未识别到明确的岗位关键词" : String.join(" / ", keywords);

        pushStep(emitter, clientGone, "jobs", "检索站内岗位库",
            keywords.isEmpty() ? "缺少岗位条件，已跳过" : "条件：" + kwText, "loading");
        List<JobHit> jobs = retrieval.searchJobs(keywords, 5);
        for (JobHit job : jobs) {
            StringBuilder desc = new StringBuilder();
            appendPart(desc, job.company());
            appendPart(desc, job.city());
            appendPart(desc, job.education());
            appendPart(desc, job.batch());
            appendPart(desc, "公告未注明".equals(job.deadline()) ? null : "截止 " + job.deadline());
            sources.add(new Source("J" + (sources.size() + 1),
                job.company().isBlank() ? job.title() : job.title() + " · " + job.company(),
                "/jobs/" + job.id(), desc.toString(), job.requirements(), "job"));
        }
        pushStep(emitter, clientGone, "jobs", "检索站内岗位库",
            jobs.isEmpty() ? "没有命中的岗位" : "命中 " + jobs.size() + " 个岗位", "success");

        String query = keywords.isEmpty() ? question : String.join(" ", keywords);
        pushStep(emitter, clientGone, "web", "联网搜索", "关键词：" + shorten(query, 30), "loading");
        List<Source> web = retrieval.searchWeb(query);
        for (Source item : web) {
            sources.add(new Source("W" + (sources.size() + 1), item.title(), item.url(),
                item.description(), item.detail(), "web"));
        }
        pushStep(emitter, clientGone, "web", "联网搜索",
            web.isEmpty() ? "没有可用的联网结果" : "命中 " + web.size() + " 条结果", "success");

        return new Retrieved(buildContext(jobs, web), jobs);
    }

    private String buildContext(List<JobHit> jobs, List<Source> web) {
        if (jobs.isEmpty() && web.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("以下是刚刚检索到的资料，回答时优先使用它们；");
        sb.append("提到岗位要写清岗位名与公司，不要编造资料里没有的岗位、链接或数字。\n");
        if (!jobs.isEmpty()) {
            sb.append("\n【站内岗位库】\n");
            int index = 1;
            for (JobHit job : jobs) {
                sb.append(index++).append(". ").append(job.title());
                if (!job.company().isBlank()) {
                    sb.append(" · ").append(job.company());
                }
                StringBuilder meta = new StringBuilder();
                appendPart(meta, job.city());
                appendPart(meta, job.education());
                appendPart(meta, job.batch());
                appendPart(meta, job.deadline());
                if (meta.length() > 0) {
                    sb.append("（").append(meta).append("）");
                }
                if (!job.requirements().isBlank()) {
                    sb.append("\n   要求：").append(job.requirements());
                }
                sb.append("\n");
            }
        }
        if (!web.isEmpty()) {
            sb.append("\n【联网结果】\n");
            for (Source item : web) {
                sb.append("- ").append(item.title());
                String body = item.detail() == null || item.detail().isBlank()
                    ? item.description() : item.detail();
                if (!body.isBlank()) {
                    sb.append("：").append(body);
                }
                sb.append("（").append(item.url()).append("）\n");
            }
        }
        return sb.toString();
    }

    private static void appendPart(StringBuilder sb, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        if (sb.length() > 0) {
            sb.append(" ｜ ");
        }
        sb.append(value);
    }

    private static String shorten(String value, int max) {
        if (value == null) {
            return "";
        }
        String flat = value.replaceAll("\\s+", " ").trim();
        return flat.length() <= max ? flat : flat.substring(0, max) + "…";
    }

    /** 推一条事件；客户端已断开就静默丢弃（置位后本回合不再尝试） */
    private void push(SseEmitter emitter, AtomicBoolean clientGone, String event, Object payload) {
        if (clientGone.get()) {
            return;
        }
        try {
            send(emitter, event, objectMapper.writeValueAsString(payload));
        } catch (Exception ex) {
            clientGone.set(true);
            log.warn("SSE 推送失败（客户端可能已断开）：{}", ex.getMessage());
        }
    }

    /** 思考步骤：key 相同的后到事件覆盖前一条，前端按 key 更新状态即可 */
    private void pushStep(SseEmitter emitter, AtomicBoolean clientGone, String key, String title,
                          String description, String status) {
        java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("key", key);
        payload.put("title", title);
        payload.put("description", description);
        payload.put("status", status);
        push(emitter, clientGone, "step", payload);
    }

    /** 来源清单整表下发：前端 Sources 组件一次性替换，不做增量合并 */
    private void pushSources(SseEmitter emitter, AtomicBoolean clientGone, List<Source> sources) {
        List<java.util.Map<String, Object>> items = new ArrayList<>();
        for (Source source : sources) {
            java.util.Map<String, Object> item = new java.util.LinkedHashMap<>();
            item.put("key", source.key());
            item.put("title", source.title());
            item.put("url", source.url());
            item.put("description", source.description());
            item.put("kind", source.kind());
            items.add(item);
        }
        push(emitter, clientGone, "sources", java.util.Map.of("items", items));
    }

    /** A2UI 命令整批下发：前端按顺序折叠成 surface，再交给 catalog 渲染 */
    private void pushUi(SseEmitter emitter, AtomicBoolean clientGone,
                        java.util.List<java.util.Map<String, Object>> commands) {
        push(emitter, clientGone, "ui", java.util.Map.of("commands", commands));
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

    /** 一轮检索的产物：拼好的上下文 + 命中的岗位（卡片要用） */
    private record Retrieved(String context, List<JobHit> jobs) {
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

    private void send(SseEmitter emitter, String event, String json) throws Exception {
        emitter.send(SseEmitter.event().name(event).data(json));
    }

    @PreDestroy
    private void shutdown() {
        chatExecutor.shutdownNow();
    }
}
