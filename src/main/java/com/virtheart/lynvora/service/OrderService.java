package com.virtheart.lynvora.service;

import com.virtheart.lynvora.entity.VhOrder;
import com.virtheart.lynvora.entity.dto.CreateOrderDTO;
import com.virtheart.lynvora.entity.vo.OrderVO;
import com.virtheart.lynvora.entity.vo.PayChannelVO;
import com.virtheart.lynvora.service.WechatPayService.WechatTransaction;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * 支付订单。权益只在渠道回调验签通过后发放——客户端说「我付了」永远不算数。
 */
public interface OrderService {

    /** 当前可用的支付渠道（后台开关决定）；匿名可查，权益页据此渲染渠道选择 */
    List<PayChannelVO> availableChannels();

    /** 创建订单。金额按商品由服务端重算，不信客户端传值；渠道必须处于启用状态 */
    VhOrder create(Long userId, CreateOrderDTO dto);

    /**
     * 处理支付宝异步通知：验签 → 比对金额 → 幂等发货。
     *
     * @return true 表示可以回 success；false 回 failure（让渠道重试）
     */
    boolean handleAlipayNotify(Map<String, String> params);

    /**
     * 处理微信支付成功回调（已在 {@code WechatPayService} 完成验签解密）：比对金额 → 幂等发货。
     *
     * @return true 表示可以回 success；false 回 failure（让微信重试）
     */
    boolean handleWechatNotify(WechatTransaction transaction);

    /**
     * 我的订单。pending 且创建超时的会顺手查一次渠道（主动查询兜底）。
     */
    List<OrderVO> mine(Long userId);

    OrderVO getForUser(Long userId, String orderNo);

    /**
     * 后台确认线下收款 / 赠送已生效：走与支付回调相同的 pending → paid 闸门。
     *
     * <p>只接受 channel=manual / gift 的订单；在线支付订单必须由渠道回调发货，
     * 否则等于给未付款订单手工放行。
     *
     * @param tradeNo 线下收款凭证号；赠送订单为 null
     * @param paidAt  线下收款到账时间；赠送订单为 null（落库时保持空）
     */
    boolean markOfflinePaid(String orderNo, String tradeNo, Date paidAt);

    /**
     * 关闭超时未支付的订单（下单后超过 24 小时）。
     *
     * <p>关单前先向渠道确认一次：查到已支付就补发货，而不是把一笔真收到钱的单关掉。
     * 后台不提供手工关单入口，未支付订单只能等这条自动规则或渠道侧过期。
     *
     * @return 本次实际关掉的单数
     */
    int closeExpired();
}
