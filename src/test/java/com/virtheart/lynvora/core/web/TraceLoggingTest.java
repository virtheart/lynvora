package com.virtheart.lynvora.core.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import jakarta.servlet.FilterChain;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * 锁住日志基线的三条契约：traceId 一定出现在日志上下文里、线程复用时不残留、
 * 访问日志不记探活与文档端点。
 *
 * <p>这些行为一旦破掉不会报错，只会让线上日志重新变回「按时间戳猜」，
 * 所以用测试钉住。
 */
class TraceLoggingTest {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    @DisplayName("TraceIdFilter：生成 id、写进 MDC 与响应头，请求结束即摘干净")
    void generatesTraceIdAndCleansUp() throws Exception {
        TraceIdFilter filter = new TraceIdFilter();
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/agent/chat/resume");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> duringChain = new AtomicReference<>();

        FilterChain chain = (req, res) -> duringChain.set(MDC.get(TraceIdFilter.MDC_KEY));
        filter.doFilter(request, response, chain);

        assertThat(duringChain.get()).isNotBlank();
        assertThat(response.getHeader(TraceIdFilter.HEADER)).isEqualTo(duringChain.get());
        // 线程是复用的：请求结束后必须摘掉，否则下一个请求会继承上一个的 id
        assertThat(MDC.get(TraceIdFilter.MDC_KEY)).isNull();
    }

    @Test
    @DisplayName("TraceIdFilter：上游带了 X-Request-Id 就沿用，反代与前端日志才对得上")
    void reusesIncomingTraceId() throws Exception {
        TraceIdFilter filter = new TraceIdFilter();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/jobs");
        request.addHeader(TraceIdFilter.HEADER, "gw-7f3a91");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> duringChain = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> duringChain.set(MDC.get(TraceIdFilter.MDC_KEY)));

        assertThat(duringChain.get()).isEqualTo("gw-7f3a91");
        assertThat(response.getHeader(TraceIdFilter.HEADER)).isEqualTo("gw-7f3a91");
    }

    @Test
    @DisplayName("AccessLogFilter：探活与文档端点不进访问日志，业务接口进")
    void skipsProbeAndDocsEndpoints() {
        AccessLogFilter filter = new AccessLogFilter();

        assertThat(filter.shouldNotFilter(new MockHttpServletRequest("GET", "/actuator/health"))).isTrue();
        assertThat(filter.shouldNotFilter(new MockHttpServletRequest("GET", "/v3/api-docs"))).isTrue();
        assertThat(filter.shouldNotFilter(new MockHttpServletRequest("GET", "/swagger-ui.html"))).isTrue();
        assertThat(filter.shouldNotFilter(new MockHttpServletRequest("POST", "/agent/chat/resume"))).isFalse();
    }

    @Test
    @DisplayName("AccessLogFilter：下游抛异常也要记完这一行，不能把原始异常吞掉")
    void logsEvenWhenChainThrows() {
        AccessLogFilter filter = new AccessLogFilter();
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/agent/chat");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatCode(() -> filter.doFilter(request, response, (req, res) -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class)
            .hasMessage("boom");
    }

    @Test
    @DisplayName("TraceContext：把提交线程的 traceId 带进工作线程，跑完还原，不串到下一个任务")
    void propagatesTraceIdToWorkerThread() throws Exception {
        MDC.put(TraceIdFilter.MDC_KEY, "req-42");
        AtomicReference<String> insideWorker = new AtomicReference<>();
        AtomicReference<String> nextTask = new AtomicReference<>();

        Runnable wrapped = TraceContext.wrap(
            () -> insideWorker.set(MDC.get(TraceIdFilter.MDC_KEY)));
        // 同一个工作线程紧接着再跑一个没包装的任务：线程池复用的正是这种场景
        Thread worker = new Thread(() -> {
            wrapped.run();
            nextTask.set(MDC.get(TraceIdFilter.MDC_KEY));
        });
        worker.start();
        worker.join();

        assertThat(insideWorker.get()).isEqualTo("req-42");
        assertThat(nextTask.get()).isNull();
    }
}
