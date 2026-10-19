package com.virtheart.lynvora.core.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.virtheart.lynvora.entity.VhLlmModel;
import io.agentscope.core.model.ChatResponse;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.model.Model;
import io.agentscope.core.model.ModelHttpException;
import io.agentscope.core.model.ToolSchema;
import java.util.List;
import java.util.concurrent.Semaphore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;

/**
 * 模型降级路由的行为约束。
 *
 * <p>核心规则只有一条：<b>只在首个响应块到达之前降级</b>。已经吐字之后再换模型，会把两个
 * 模型的输出拼成一段回答，比直接报错更糟。这条规则最容易在重构时被破坏，所以单独锁住。
 */
@ExtendWith(MockitoExtension.class)
class LlmModelRouterTest {

    @Mock
    private LlmModelCatalog catalog;

    @Mock
    private LlmModelFactory factory;

    private LlmModelRouter router;

    @BeforeEach
    void setUp() {
        lenient().when(catalog.occupy(any()))
            .thenReturn(new LlmModelCatalog.Slot(new Semaphore(1), 1));
    }

    private static VhLlmModel row(String code) {
        VhLlmModel model = new VhLlmModel();
        model.setModelCode(code);
        model.setEnableThinking(1);
        model.setMaxConcurrency(1);
        return model;
    }

    /** 只实现两个抽象方法的假模型：返回给定流，名字固定 */
    private static Model modelReturning(String name, Flux<ChatResponse> flux) {
        return new Model() {
            @Override
            public Flux<ChatResponse> stream(List<io.agentscope.core.message.Msg> messages,
                                             List<ToolSchema> tools, GenerateOptions options) {
                return flux;
            }

            @Override
            public String getModelName() {
                return name;
            }
        };
    }

    private LlmModelRouter routerOf(Model first, Model second, VhLlmModel firstRow, VhLlmModel secondRow) {
        when(factory.create(any()))
            .thenAnswer(invocation -> {
                LlmModelCatalog.Callable callable = invocation.getArgument(0);
                return callable.model().getModelCode().equals(firstRow.getModelCode()) ? first : second;
            });
        return new LlmModelRouter(catalog, factory, List.of(
            new LlmModelCatalog.Callable(firstRow),
            new LlmModelCatalog.Callable(secondRow)));
    }

    @Test
    @DisplayName("首个响应块之前失败：降级到下一个候选")
    void fallsBackBeforeFirstToken() {
        VhLlmModel primary = row("primary");
        VhLlmModel backup = row("backup");
        router = routerOf(
            modelReturning("primary", Flux.error(new RuntimeException("上游 500"))),
            modelReturning("backup", Flux.just(mock(ChatResponse.class))),
            primary, backup);

        List<ChatResponse> received = router.stream(List.of(), List.of(), null)
            .collectList().block();

        assertThat(received).hasSize(1);
        assertThat(router.attemptsUsed()).isEqualTo(2);
        assertThat(router.activeCallable().model().getModelCode()).isEqualTo("backup");
        assertThat(router.getModelName()).isEqualTo("backup");
    }

    @Test
    @DisplayName("已经开始吐字之后再失败：不降级，错误直接抛出")
    void doesNotFallBackAfterFirstToken() {
        VhLlmModel primary = row("primary");
        VhLlmModel backup = row("backup");
        router = routerOf(
            modelReturning("primary", Flux.concat(
                Flux.just(mock(ChatResponse.class)),
                Flux.error(new RuntimeException("流中断")))),
            modelReturning("backup", Flux.just(mock(ChatResponse.class))),
            primary, backup);

        assertThatThrownBy(() -> router.stream(List.of(), List.of(), null).blockLast())
            .hasMessageContaining("流中断");
        assertThat(router.attemptsUsed()).isEqualTo(1);
    }

    @Test
    @DisplayName("401/403 是密钥本身的问题：不换同密钥的其它模型")
    void doesNotFallBackOnAuthFailure() {
        VhLlmModel primary = row("primary");
        VhLlmModel backup = row("backup");
        router = routerOf(
            modelReturning("primary", Flux.error(new HttpError(401))),
            modelReturning("backup", Flux.just(mock(ChatResponse.class))),
            primary, backup);

        assertThatThrownBy(() -> router.stream(List.of(), List.of(), null).blockLast())
            .isInstanceOf(HttpError.class);
        assertThat(router.attemptsUsed()).isEqualTo(1);
    }

    @Test
    @DisplayName("候选集为空：直接报错，不发请求")
    void emptyCandidatesFailFast() {
        router = new LlmModelRouter(catalog, factory, List.of());

        assertThatThrownBy(() -> router.stream(List.of(), List.of(), null).blockLast())
            .hasMessageContaining("没有可调度模型");
        verify(factory, never()).create(any());
    }

    @Test
    @DisplayName("并发位被占满：跳过该候选，继续往下走")
    void skipsCandidateWhenNoSlot() {
        VhLlmModel primary = row("primary");
        VhLlmModel backup = row("backup");
        when(catalog.occupy(primary)).thenReturn(null);
        when(factory.create(any())).thenReturn(modelReturning("backup", Flux.just(mock(ChatResponse.class))));
        router = new LlmModelRouter(catalog, factory, List.of(
            new LlmModelCatalog.Callable(primary),
            new LlmModelCatalog.Callable(backup)));

        router.stream(List.of(), List.of(), null).blockLast();

        assertThat(router.activeCallable().model().getModelCode()).isEqualTo("backup");
        assertThat(router.attemptsUsed()).isEqualTo(1);
    }

    /** 带 HTTP 状态码的假异常：ModelHttpException 是接口，实现它即可被路由识别 */
    static class HttpError extends RuntimeException implements ModelHttpException {

        private final int status;

        HttpError(int status) {
            super("HTTP " + status);
            this.status = status;
        }

        @Override
        public Integer getStatusCode() {
            return status;
        }
    }
}
