package com.virtheart.lynvora.core.web;

import io.sentry.SentryWrapper;
import org.slf4j.MDC;

import java.util.Map;

/**
 * 把提交线程的 MDC 与 Sentry scope 带到工作线程。
 *
 * <p>AI 回合跑在自建的 {@code agent-chat} 线程池里，不是 Tomcat 线程：
 * 不显式搬运的话，回合内的所有日志都没有 traceId，事件也接不上请求那条链路。
 * 定时任务、异步回调同理。
 *
 * <p>{@link SentryWrapper#wrapRunnable} 会在提交时 fork 一份 scope，在任务线程上设为当前，
 * 结束后自动还原——回合里打上的 conversation / user 标签不会串到下一个任务。
 *
 * <p>MDC 用完必须还原而不是清空：线程池复用线程，残留的 id 会串到下一个任务上。
 */
public final class TraceContext {

    private TraceContext() {
    }

    /** 把当前线程的 MDC 快照与 Sentry scope 绑定到任务上，执行期间生效，结束后还原 */
    public static Runnable wrap(Runnable task) {
        Map<String, String> captured = MDC.getCopyOfContextMap();
        Runnable withMdc = () -> {
            Map<String, String> previous = MDC.getCopyOfContextMap();
            if (captured == null) {
                MDC.clear();
            } else {
                MDC.setContextMap(captured);
            }
            try {
                task.run();
            } finally {
                if (previous == null) {
                    MDC.clear();
                } else {
                    MDC.setContextMap(previous);
                }
            }
        };
        return SentryWrapper.wrapRunnable(withMdc);
    }
}
