package com.virtheart.lynvora.task;

import com.virtheart.lynvora.core.order.OrderTimeout;
import com.virtheart.lynvora.service.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 超时关单：每分钟扫一次「下单满 24 小时仍未支付」的订单。
 *
 * <p>为什么用扫表而不是延迟消息：订单量很小，{@code (status, create_time)} 已有联合索引，
 * 每分钟一次范围查询 + 最多 200 条的批量处理，成本可以忽略；也省掉一套 MQ 的运维。
 * 等量级真的上来，把这个触发层换成延迟消息即可，{@link OrderService#closeExpired()} 里的
 * 业务判断（先查渠道、再抢状态闸门）不用动。
 *
 * <p>关单前会向渠道确认一次：查到已支付就补发货，避免「用户 23:59 付款、通知 24:01 才到」
 * 被误关。渠道侧同时设置了相同的 24 小时 {@code time_expire}，到点后用户必须重新下单。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderCloseTask {

    private final OrderService orderService;

    /** 每分钟第 0 秒跑；扫描本身是索引范围查询，空跑代价极低 */
    @Scheduled(cron = "0 * * * * ?")
    public void closeExpiredOrders() {
        try {
            int closed = orderService.closeExpired();
            if (closed > 0) {
                log.info("超时关单完成: closed={} ttl={}", closed, OrderTimeout.TTL);
            }
        } catch (Exception ex) {
            // 任务异常不能影响调度线程：记下来，下一分钟继续
            log.error("超时关单失败: {}", ex.getMessage(), ex);
        }
    }
}
