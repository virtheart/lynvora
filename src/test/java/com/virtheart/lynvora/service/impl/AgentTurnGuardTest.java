package com.virtheart.lynvora.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import com.virtheart.lynvora.core.metrics.LynvoraMetrics;

/**
 * 回合并发闸：并发回合会各自通过余额预检，不设上限就能把余额刷成大额负数。
 * 这里锁住四件事：计数、超限回滚、Redis 故障时放行、超限记指标。
 */
@ExtendWith(MockitoExtension.class)
class AgentTurnGuardTest {

    private static final Long USER = 2111053215909855235L;
    private static final String KEY = "agent:turn:" + USER;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOps;

    /** 真注册表而不是 mock：拒绝计数要能真的落在表上才算锁住行为 */
    private SimpleMeterRegistry registry;

    private AgentTurnGuard guard;

    @BeforeEach
    void setUp() {
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
        registry = new SimpleMeterRegistry();
        guard = new AgentTurnGuard(redisTemplate, new LynvoraMetrics(registry));
    }

    @Test
    @DisplayName("首次占用：计数为 1 时设置过期时间")
    void firstAcquireSetsTtl() {
        when(valueOps.increment(KEY)).thenReturn(1L);

        assertThat(guard.tryAcquire(USER)).isTrue();
        verify(redisTemplate).expire(KEY, Duration.ofSeconds(200));
    }

    @Test
    @DisplayName("未超限：不再刷新 TTL，避免键变成永久")
    void subsequentAcquireDoesNotRefreshTtl() {
        when(valueOps.increment(KEY)).thenReturn(2L);

        assertThat(guard.tryAcquire(USER)).isTrue();
        verify(redisTemplate, never()).expire(anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("超过上限：拒绝并把自己加的那一位退回去")
    void overLimitRollsBack() {
        when(valueOps.increment(KEY)).thenReturn(AgentTurnGuard.MAX_CONCURRENT_TURNS + 1L);

        assertThat(guard.tryAcquire(USER)).isFalse();
        verify(valueOps).decrement(KEY);
    }

    @Test
    @DisplayName("超限拒绝：记一次 rejected 指标，运维靠它发现前端在多开")
    void overLimitRecordsMetric() {
        when(valueOps.increment(KEY)).thenReturn(AgentTurnGuard.MAX_CONCURRENT_TURNS + 1L);

        assertThat(guard.tryAcquire(USER)).isFalse();

        Counter rejected = registry.find("agent.turns").tag("outcome", "rejected").counter();
        assertThat(rejected).isNotNull();
        assertThat(rejected.count()).isEqualTo(1d);
    }

    @Test
    @DisplayName("Redis 故障：放行，不因为限流组件把聊天拖死")
    void redisFailureFailsOpen() {
        when(valueOps.increment(KEY)).thenThrow(new RuntimeException("connection refused"));

        assertThat(guard.tryAcquire(USER)).isTrue();
    }

    @Test
    @DisplayName("归还到 0：删键，不留一堆值为 0 的键")
    void releaseDeletesKeyAtZero() {
        when(valueOps.decrement(KEY)).thenReturn(0L);

        guard.release(USER);
        verify(redisTemplate).delete(KEY);
    }

    @Test
    @DisplayName("还有其它回合在跑：只减计数，不删键")
    void releaseKeepsKeyWhenOthersRemain() {
        when(valueOps.decrement(KEY)).thenReturn(2L);

        guard.release(USER);
        verify(redisTemplate, never()).delete(anyString());
    }
}
