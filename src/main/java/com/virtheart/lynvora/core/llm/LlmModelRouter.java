package com.virtheart.lynvora.core.llm;

import com.virtheart.lynvora.entity.VhLlmModel;
import io.agentscope.core.message.Msg;
import io.agentscope.core.model.ChatResponse;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.model.Model;
import io.agentscope.core.model.ModelHttpException;
import io.agentscope.core.model.ToolSchema;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Flux;

/**
 * 按 vh_llm_model 的启用状态、priority、并发上限挑模型并依次降级的一次性 Model。
 *
 * <p>调度规则与 CueServer 同源：候选按 priority 升序，逐个占并发位——占不到就往下走，
 * 占到了才发请求。只在首个响应块到达之前降级：已经开始吐字之后再出错就不换了，
 * 那会把两个模型的输出拼成一段回答，比直接报错更糟。实例按调用创建，候选快照与
 * 计数不需要并发防护。
 *
 * <p>与 CueServer 的差异：没有独立调用日志表（Lynvora 把 usage 记在消息行上，由会话层扣费），
 * 失败处理只记日志——自动摘除/冷却等真实报错出现后再收紧。
 */
@Slf4j
public class LlmModelRouter implements Model {

    /** 判定为上游额度耗尽的关键字：HTTP 402 或文案命中（与 CueServer 同一启发式） */
    private static final List<String> QUOTA_HINTS = List.of("quota", "arrear", "insufficient_balance", "额度", "欠费");

    private final LlmModelCatalog catalog;

    private final LlmModelFactory factory;

    private final List<LlmModelCatalog.Callable> candidates;

    private final AtomicReference<String> activeModelCode = new AtomicReference<>("lynvora-router");

    /** 最后一次真正发出去的候选：回显「这次回答是谁给的」，也是计价取单价的地方 */
    private final AtomicReference<LlmModelCatalog.Callable> activeCallable = new AtomicReference<>();

    private final AtomicInteger attempts = new AtomicInteger();

    private final AtomicReference<Throwable> lastError = new AtomicReference<>();

    public LlmModelRouter(LlmModelCatalog catalog, LlmModelFactory factory,
                          List<LlmModelCatalog.Callable> candidates) {
        this.catalog = catalog;
        this.factory = factory;
        this.candidates = candidates;
    }

    @Override
    public Flux<ChatResponse> stream(List<Msg> messages, List<ToolSchema> tools, GenerateOptions options) {
        if (candidates.isEmpty()) {
            return Flux.error(new IllegalStateException(
                "vh_llm_model 没有可调度模型：全部停用，或并发位已满"));
        }
        return attempt(0, messages, tools, options);
    }

    @Override
    public String getModelName() {
        return activeModelCode.get();
    }

    /** 最后实发的模型候选；调用结束后取它计价 */
    public LlmModelCatalog.Callable activeCallable() {
        return activeCallable.get();
    }

    /** 本次一共试了几个候选（诊断用） */
    public int attemptsUsed() {
        return attempts.get();
    }

    private Flux<ChatResponse> attempt(int index, List<Msg> messages, List<ToolSchema> tools,
                                       GenerateOptions options) {
        if (index >= candidates.size()) {
            Throwable error = lastError.get();
            return Flux.error(error != null ? error
                : new IllegalStateException("候选模型全部不可用，共 " + candidates.size() + " 个"));
        }
        LlmModelCatalog.Callable callable = candidates.get(index);
        LlmModelCatalog.Slot slot = catalog.occupy(callable.model());
        if (slot == null) {
            log.info("模型 {} 并发位已满，尝试下一个候选", callable.model().getModelCode());
            return attempt(index + 1, messages, tools, options);
        }
        attempts.incrementAndGet();
        return Flux.defer(() -> {
            Model model;
            try {
                model = factory.create(callable);
            } catch (RuntimeException ex) {
                log.error("模型 {} 构造失败：{}", callable.model().getModelCode(), ex.getMessage(), ex);
                catalog.release(slot);
                lastError.compareAndSet(null, ex);
                return attempt(index + 1, messages, tools, options);
            }
            activeCallable.set(callable);
            activeModelCode.set(callable.model().getModelCode());
            return model.stream(messages, tools, effectiveOptions(callable.model(), options))
                .switchOnFirst((signal, flux) -> {
                    if (signal.isOnError()) {
                        Throwable error = signal.getThrowable();
                        catalog.release(slot);
                        lastError.compareAndSet(null, error);
                        log.warn("模型 {} 调用失败：{}", callable.model().getModelCode(), rootMessage(error));
                        if (isAuthFailure(error)) {
                            // 401/403 是这把密钥本身的问题：换同密钥的下一个模型没有意义
                            return Flux.error(error);
                        }
                        return attempt(index + 1, messages, tools, options);
                    }
                    return flux.doFinally(signalType -> catalog.release(slot));
                });
        });
    }

    /**
     * 调用方显式给的值优先；模型行上的思考开关与输出上限兜底。
     *
     * <p>思考开关必须走 additionalBodyParam：OpenAI 兼容扩展不读构造上下文上的思考配置。
     * enable_thinking=0 才显式下发 false——1 表示「跟随模型默认」，不传这个字段
     * （DeepSeek 系默认思考，传 true 反而可能与部分网关的参数校验打架）。
     */
    private GenerateOptions effectiveOptions(VhLlmModel row, GenerateOptions options) {
        GenerateOptions.Builder builder = GenerateOptions.builder();
        boolean filled = false;
        if (row.getEnableThinking() != null && row.getEnableThinking() == 0) {
            builder.additionalBodyParam("enable_thinking", false);
            filled = true;
        }
        if (!filled) {
            return options;
        }
        return options == null ? builder.build() : GenerateOptions.mergeOptions(options, builder.build());
    }

    private boolean isAuthFailure(Throwable error) {
        Integer status = httpStatusOf(error);
        return status != null && (status == 401 || status == 403);
    }

    private boolean isQuotaExhausted(Throwable error) {
        Integer status = httpStatusOf(error);
        if (status != null && status == 402) {
            return true;
        }
        String message = String.valueOf(rootMessage(error)).toLowerCase(Locale.ROOT);
        return QUOTA_HINTS.stream().anyMatch(message::contains);
    }

    private Integer httpStatusOf(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof ModelHttpException http) {
                return http.getStatusCode();
            }
            current = current.getCause() == current ? null : current.getCause();
        }
        return null;
    }

    private String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }
}
