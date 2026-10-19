package com.virtheart.lynvora.core.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Component;

/**
 * 业务指标的唯一出口：AI 回合的结局、耗时、额度消耗与在跑数量。
 *
 * <p>micrometer 的 JVM/HTTP 指标由 actuator 自动配置自带，这里只补「这个产品自己的事」：
 * 运维真正会盯的几个问题——回合成没成、卡了多久、烧了多少额度、此刻有几人在等模型——
 * 恰好都在业务路径上，框架指标答不了。
 *
 * <p>标签只放低基线的维度：结局（5 个值）与模型编码（后台配置的行数个位数）。
 * user/conversation 这类高基数标签一律不进，会把 Prometheus 撑爆。
 *
 * <p>注册表由 Spring 装配：classpath 上有 micrometer-registry-prometheus 时就是
 * PrometheusMeterRegistry，/actuator/prometheus 直接抓走。指标是旁路——写点都不依赖
 * 这里的返回值，注册表出问题也不该把聊天带崩。
 */
@Component
public class LynvoraMetrics {

    /** 回合正常收尾：done 已推送，账已扣 */
    public static final String OUTCOME_SUCCESS = "success";

    /** 回合中断：模型流抛异常，部分输出已落库、不计费 */
    public static final String OUTCOME_ERROR = "error";

    /** 回合暂停：写工具等待用户确认，实例挂起，等 resume 继续 */
    public static final String OUTCOME_SUSPENDED = "suspended";

    /** 被并发闸挡下：同一用户已有 3 个回合在跑，返回 429 */
    public static final String OUTCOME_REJECTED = "rejected";

    private final MeterRegistry registry;

    /** 在跑回合数：turnStarted 加一、每种结局减一。一个回合一条 SSE，两者同生同灭 */
    private final AtomicInteger turnsActive = new AtomicInteger();

    public LynvoraMetrics(MeterRegistry registry) {
        this.registry = registry;
        Gauge.builder("agent.turns.active", turnsActive, AtomicInteger::get)
            .description("进行中的 AI 会话回合数（含等待用户确认的暂停回合）")
            .register(registry);
    }

    /** 回合开跑（只含被闸门放行的）：与结局分开记，「跑到一半」才有数可对 */
    public void turnStarted() {
        turnsActive.incrementAndGet();
        counter("started").increment();
    }

    /** 并发闸拒绝：用户看到 429，运维看到这个计数上涨就该查前端是不是在多开 */
    public void turnRejected() {
        counter(OUTCOME_REJECTED).increment();
    }

    /**
     * 回合收尾：记账、记时、记 token。
     *
     * @param outcome {@link #OUTCOME_SUCCESS} 或 {@link #OUTCOME_SUSPENDED}
     */
    public void turnFinished(String outcome, String modelCode, long durationMs,
                             int credits, int inputTokens, int outputTokens) {
        turnsActive.updateAndGet(current -> Math.max(current - 1, 0));
        String model = normalize(modelCode);
        counter(outcome, model).increment();
        Timer.builder("agent.turn.duration")
            .tag("outcome", outcome)
            .tag("model", model)
            .register(registry)
            .record(durationMs, TimeUnit.MILLISECONDS);
        summary("agent.turn.credits", model).record(Math.max(credits, 0));
        summary("agent.turn.input.tokens", model).record(Math.max(inputTokens, 0));
        summary("agent.turn.output.tokens", model).record(Math.max(outputTokens, 0));
    }

    /** 回合中断：时长照记（失败也要知道卡了多久），token 不计 */
    public void turnFailed(String modelCode, long durationMs) {
        turnsActive.updateAndGet(current -> Math.max(current - 1, 0));
        String model = normalize(modelCode);
        counter(OUTCOME_ERROR, model).increment();
        Timer.builder("agent.turn.duration")
            .tag("outcome", OUTCOME_ERROR)
            .tag("model", model)
            .register(registry)
            .record(durationMs, TimeUnit.MILLISECONDS);
    }

    /** 模型编码缺失（恢复回合没登记模型）时归一到 unknown：micrometer 的 tag 值不允许 null */
    private static String normalize(String modelCode) {
        return modelCode == null || modelCode.isBlank() ? "unknown" : modelCode;
    }

    private Counter counter(String outcome) {
        return counter(outcome, "unknown");
    }

    private Counter counter(String outcome, String modelCode) {
        return Counter.builder("agent.turns")
            .tag("outcome", outcome)
            .tag("model", normalize(modelCode))
            .description("AI 会话回合计数，按结局与模型拆分")
            .register(registry);
    }

    private DistributionSummary summary(String name, String modelCode) {
        return DistributionSummary.builder(name)
            .tag("model", normalize(modelCode))
            .register(registry);
    }
}
