package com.virtheart.lynvora.core.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 锁住指标组件的两条语义：在跑数随回合生灭，token/额度取非负。
 * 计数本身micrometer 已保证，这里不重复验。
 */
class LynvoraMetricsTest {

    private SimpleMeterRegistry registry;

    private LynvoraMetrics metrics;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        metrics = new LynvoraMetrics(registry);
    }

    @Test
    @DisplayName("回合生命周期：started 占一个在跑位，finished 归零并落结局/耗时/token")
    void turnLifecycle() {
        metrics.turnStarted();
        assertThat(registry.get("agent.turns.active").gauge().value()).isEqualTo(1d);

        metrics.turnFinished(LynvoraMetrics.OUTCOME_SUCCESS, "deepseek", 1_200, 3, 100, 10);

        assertThat(registry.get("agent.turns.active").gauge().value()).isZero();
        Counter success = registry.find("agent.turns")
            .tag("outcome", LynvoraMetrics.OUTCOME_SUCCESS).counter();
        assertThat(success).isNotNull();
        assertThat(success.count()).isEqualTo(1d);

        Timer duration = registry.find("agent.turn.duration")
            .tag("outcome", LynvoraMetrics.OUTCOME_SUCCESS).timer();
        assertThat(duration).isNotNull();
        assertThat(duration.count()).isEqualTo(1L);
        assertThat(duration.totalTime(java.util.concurrent.TimeUnit.MILLISECONDS)).isEqualTo(1_200d);

        assertThat(registry.find("agent.turn.credits").summary().count()).isEqualTo(1L);
        assertThat(registry.find("agent.turn.credits").summary().totalAmount()).isEqualTo(3d);
        assertThat(registry.find("agent.turn.input.tokens").summary().totalAmount()).isEqualTo(100d);
    }

    @Test
    @DisplayName("负值夹到 0：usage 缺失时不让分布 Summary 记出负数")
    void negativeValuesAreClamped() {
        metrics.turnStarted();
        metrics.turnFinished(LynvoraMetrics.OUTCOME_SUCCESS, "deepseek", 0, -1, -1, -1);

        assertThat(registry.find("agent.turn.credits").summary().totalAmount()).isZero();
        assertThat(registry.find("agent.turn.input.tokens").summary().totalAmount()).isZero();
    }

    @Test
    @DisplayName("失败回合：记时长与 error 结局，但不在跑数要归零")
    void failedTurnStillReleasesActive() {
        metrics.turnStarted();
        metrics.turnFailed("deepseek", 800);

        assertThat(registry.get("agent.turns.active").gauge().value()).isZero();
        assertThat(registry.find("agent.turns")
            .tag("outcome", LynvoraMetrics.OUTCOME_ERROR).counter().count()).isEqualTo(1d);
        assertThat(registry.find("agent.turn.duration")
            .tag("outcome", LynvoraMetrics.OUTCOME_ERROR).timer().count()).isEqualTo(1L);
    }

    @Test
    @DisplayName("被闸门拒绝：记 rejected，但不占在跑位（回合根本没起来）")
    void rejectedDoesNotActivate() {
        metrics.turnRejected();

        assertThat(registry.get("agent.turns.active").gauge().value()).isZero();
        assertThat(registry.find("agent.turns")
            .tag("outcome", LynvoraMetrics.OUTCOME_REJECTED).counter().count()).isEqualTo(1d);
    }

    @Test
    @DisplayName("模型为 null 时落到 unknown，不因为空标签把指标丢掉")
    void unknownModelTag() {
        metrics.turnFinished(LynvoraMetrics.OUTCOME_SUCCESS, null, 10, 0, 0, 0);

        assertThat(registry.find("agent.turns").tag("model", "unknown").counter()).isNotNull();
    }
}
