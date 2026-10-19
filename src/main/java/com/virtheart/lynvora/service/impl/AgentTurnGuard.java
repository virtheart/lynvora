package com.virtheart.lynvora.service.impl;

import java.time.Duration;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.virtheart.lynvora.core.metrics.LynvoraMetrics;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 单用户的会话回合并发闸。
 *
 * <p>额度是「先查余额、回合结束再扣」的两段式：同一用户并发起多个回合时，每个回合都能通过
 * 入口的余额预检，扣费阶段又不加锁，理论上能把余额刷成大额负数。彻底的做法是把扣费改成
 * 带余额条件的原子写入，但那会让「账面允许负、充值冲抵」这个既有约定失效——扣不进去的那一
 * 回合等于白送。这里选择限制并发回合数：超额只发生在「上限 × 单回合成本」以内，账仍然记得全。
 *
 * <p>计数放 Redis 而不是进程内 Map：多实例部署时每个实例各算一份就失去意义，而 Redis 本来
 * 就在链路上（Sa-Token 会话、验证码都在用）。
 *
 * <p>Redis 故障时<b>放行</b>：限流是保护措施，不该成为聊天不可用的原因；宁可短暂失去这层
 * 保护，也不要让用户看到「服务异常」。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentTurnGuard {

    /** 同一用户同时进行的回合上限。前端一次只发一条，多开标签页或脚本才会撞到 */
    static final int MAX_CONCURRENT_TURNS = 3;

    /** 计数键的存活时间：比 SSE 的 180 秒硬超时多留一点余量，异常退出也能自动归零 */
    static final Duration TTL = Duration.ofSeconds(200);

    private static final String KEY_PREFIX = "agent:turn:";

    private final StringRedisTemplate redisTemplate;

    private final LynvoraMetrics metrics;

    /**
     * 占一个并发位。
     *
     * @return true 表示可以开始回合；false 表示该用户已有 {@value #MAX_CONCURRENT_TURNS} 个回合在跑
     */
    public boolean tryAcquire(Long userId) {
        String key = KEY_PREFIX + userId;
        try {
            Long current = redisTemplate.opsForValue().increment(key);
            if (current == null) {
                return true;
            }
            if (current == 1L) {
                // 只在第一次自增时设过期：每回合都刷新会把 TTL 拖成永久键
                redisTemplate.expire(key, TTL);
            }
            if (current > MAX_CONCURRENT_TURNS) {
                redisTemplate.opsForValue().decrement(key);
                // 被挡下的请求用户看到 429：这个计数持续上涨，多半是前端在多开标签页
                metrics.turnRejected();
                return false;
            }
            return true;
        } catch (RuntimeException ex) {
            log.warn("回合并发计数不可用，本次放行：{}", ex.getMessage());
            return true;
        }
    }

    /** 归还并发位；计数降到 0 就删键，避免留下一堆值为 0 的键 */
    public void release(Long userId) {
        String key = KEY_PREFIX + userId;
        try {
            Long remaining = redisTemplate.opsForValue().decrement(key);
            if (remaining != null && remaining <= 0) {
                redisTemplate.delete(key);
            }
        } catch (RuntimeException ex) {
            log.warn("回合并发计数归还失败（等待 TTL 自动归零）：{}", ex.getMessage());
        }
    }
}
