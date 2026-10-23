package com.virtheart.lynvora.core.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * 给每个请求一个 traceId，写进 MDC，并回写响应头 {@code X-Request-Id}。
 *
 * <p>在此之前全站日志没有关联字段：一次请求跨了 Tomcat 线程、agent-chat 线程、
 * 定时任务，出错时只能按时间戳猜哪几行是一伙的。现在每一行都带 {@code [traceId]}，
 * 反代与前端日志也能用同一个值对齐。
 *
 * <p>上游已经带了 {@code X-Request-Id} 就沿用（反代或网关生成的那个），
 * 这样浏览器 Network 里看到的 id 与服务端日志是同一个。
 *
 * <p>异步派发（SSE 完成回调）也要重新绑定：{@code OncePerRequestFilter} 默认跳过
 * ASYNC 派发，跳过的话那段日志又会变成无主行。id 存在 request attribute 里，
 * 第二次进来直接复用，不会重新生成。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-Id";
    public static final String MDC_KEY = "traceId";

    private static final String ATTR = TraceIdFilter.class.getName() + ".traceId";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String traceId = resolve(request);
        MDC.put(MDC_KEY, traceId);
        response.setHeader(HEADER, traceId);
        try {
            chain.doFilter(request, response);
        } finally {
            // 线程是复用的：不摘干净，下一个请求会继承上一个的 id
            MDC.remove(MDC_KEY);
        }
    }

    private String resolve(HttpServletRequest request) {
        Object cached = request.getAttribute(ATTR);
        if (cached instanceof String existing) {
            return existing;
        }
        String incoming = request.getHeader(HEADER);
        String traceId = incoming == null || incoming.isBlank()
            ? UUID.randomUUID().toString().replace("-", "").substring(0, 12)
            : incoming.trim();
        request.setAttribute(ATTR, traceId);
        return traceId;
    }

    /** SSE 的异步派发也走这个过滤器，否则完成回调那几行日志接不上 */
    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return false;
    }
}
