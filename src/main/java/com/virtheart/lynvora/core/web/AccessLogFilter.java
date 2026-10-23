package com.virtheart.lynvora.core.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 访问日志：一行一条请求，{@code 方法 路径 状态 耗时}。
 *
 * <p>之前完全没有请求级日志——线上出问题时第一句话永远是「请求到底到没到服务端」，
 * 没有这一行就只能靠猜。配合 {@link TraceIdFilter} 的 traceId，
 * 这一行是整条排查链的入口。
 *
 * <p><b>不记查询串</b>：微信回调带 {@code code}、登录带 {@code ticket}，
 * 这些落进日志就等于把凭据写进了磁盘，需要细节时按 traceId 去查业务日志。
 *
 * <p>SSE 请求在这里只记「交接到异步」的那一段（{@code async}），
 * 真正的流会在几十秒后才结束，记在这里的耗时是建立耗时而不是生成耗时。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class AccessLogFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(AccessLogFilter.class);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        long start = System.nanoTime();
        try {
            chain.doFilter(request, response);
        } finally {
            long elapsedMs = (System.nanoTime() - start) / 1_000_000;
            log.info("{} {} -> {} {}ms{}",
                request.getMethod(),
                request.getRequestURI(),
                response.getStatus(),
                elapsedMs,
                request.isAsyncStarted() ? " async" : "");
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // 预检请求只有浏览器在握手，没有排障价值
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String uri = request.getRequestURI();
        // 探活每几秒一次，文档端点只在开发期用，静态资源不归后端管：都不进访问日志
        return uri.startsWith("/actuator")
            || uri.startsWith("/swagger")
            || uri.startsWith("/v3/api-docs")
            || uri.equals("/favicon.ico");
    }
}
