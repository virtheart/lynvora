package com.virtheart.lynvora.service;

import com.virtheart.lynvora.entity.VhOrder;
import com.virtheart.lynvora.entity.dto.CreateOrderDTO;
import com.virtheart.lynvora.entity.vo.OrderVO;
import java.util.List;
import java.util.Map;

/**
 * 支付订单。权益只在渠道回调验签通过后发放——客户端说「我付了」永远不算数。
 */
public interface OrderService {

    /** 创建订单。金额按商品由服务端重算，不信客户端传值 */
    VhOrder create(Long userId, CreateOrderDTO dto);

    /**
     * 处理支付宝异步通知：验签 → 比对金额 → 幂等发货。
     *
     * @return true 表示可以回 success；false 回 failure（让渠道重试）
     */
    boolean handleAlipayNotify(Map<String, String> params);

    /**
     * 我的订单。pending 且创建超时的会顺手查一次渠道（主动查询兜底）。
     */
    List<OrderVO> mine(Long userId);

    OrderVO getForUser(Long userId, String orderNo);

    /** 关单：超时未付的订单置 closed，释放占位 */
    void closeIfExpired(VhOrder order);
}
