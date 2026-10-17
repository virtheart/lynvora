package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhOrder;
import java.math.BigDecimal;
import java.util.Date;

/**
 * 订单出参。不下发渠道密钥与签名参数——那些只在服务端。
 */
public record OrderVO(String orderNo, String kind, Long planId, BigDecimal amount, Integer credits,
                      String status, String channel, Date paidAt) {

    public static OrderVO of(VhOrder order) {
        return new OrderVO(order.getOrderNo(), order.getKind(), order.getPlanId(), order.getAmountYuan(),
            order.getCredits(), order.getStatus(), order.getChannel(), order.getPaidAt());
    }
}
