package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.entity.VhOrder;
import com.virtheart.lynvora.entity.VhPlan;
import com.virtheart.lynvora.entity.dto.CreateOrderDTO;
import com.virtheart.lynvora.entity.vo.OrderVO;
import com.virtheart.lynvora.entity.vo.PayChannelVO;
import com.virtheart.lynvora.mapper.VhOrderMapper;
import com.virtheart.lynvora.mapper.VhPlanMapper;
import com.virtheart.lynvora.service.AgentCreditService;
import com.virtheart.lynvora.service.AlipayService;
import com.virtheart.lynvora.service.MembershipService;
import com.virtheart.lynvora.service.OrderService;
import com.virtheart.lynvora.service.VhPayChannelService;
import com.virtheart.lynvora.service.WechatPayService;
import com.virtheart.lynvora.service.WechatPayService.WechatTransaction;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 订单与发货。
 *
 * <p>发货的唯一闸门是状态转换：{@code UPDATE ... SET status='paid' WHERE status='pending'}，
 * 抢到行锁的那个请求才有资格发货。渠道回调重放、用户连点、主动查询兜底三条路都走这道闸，
 * 不会出现「一笔订单发两次货」。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderServiceImpl extends MPJBaseServiceImpl<VhOrderMapper, VhOrder>
    implements OrderService {

    private static final String KIND_MEMBERSHIP = "membership";
    private static final String KIND_CREDIT = "credit";
    private static final String STATUS_PENDING = "pending";
    private static final String STATUS_PAID = "paid";
    private static final String STATUS_CLOSED = "closed";

    /** 购买比例与最低价与 AgentCreditService 保持一致（10 元 = 1000 Credits） */
    private static final int CREDITS_PER_YUAN = 100;
    private static final int MIN_PURCHASE_YUAN = 1;

    /** 订单超时：超过这个时间未付就关单 */
    private static final Duration ORDER_TTL = Duration.ofMinutes(30);

    /** 主动查询兜底的节流：同一订单 10 秒内最多问一次渠道 */
    private static final Duration QUERY_THROTTLE = Duration.ofSeconds(10);
    private static final Duration QUERY_MIN_AGE = Duration.ofSeconds(15);

    private final VhPlanMapper planMapper;
    private final MembershipService membershipService;
    private final AgentCreditService agentCreditService;
    private final AlipayService alipayService;
    private final WechatPayService wechatPayService;
    private final VhPayChannelService payChannelService;

    /** orderNo -> 上次主动查询时间；进程内节流，重启即失效，无副作用 */
    private final Map<String, Instant> lastQueryAt = new ConcurrentHashMap<>();

    private final SecureRandom random = new SecureRandom();

    @Override
    public List<PayChannelVO> availableChannels() {
        List<PayChannelVO> result = new ArrayList<>();
        if (payChannelService.enabled("alipay")) {
            result.add(new PayChannelVO("alipay", "支付宝", "跳转支付宝收银台完成支付", true));
        }
        if (payChannelService.enabled("wechat")) {
            result.add(new PayChannelVO("wechat", "微信支付", "扫码或调起微信完成支付", true));
        }
        return result;
    }

    @Override
    @Transactional
    public VhOrder create(Long userId, CreateOrderDTO dto) {
        String channel = dto.channel() == null || dto.channel().isBlank() ? "alipay" : dto.channel().trim();
        if (!payChannelService.enabled(channel)) {
            throw new BizException(503, "该支付渠道未配置或未启用，请联系管理员");
        }

        VhOrder order = new VhOrder();
        order.setOrderNo(newOrderNo());
        order.setUserId(userId);
        order.setStatus(STATUS_PENDING);
        order.setChannel(channel);

        if (dto.membershipOrder()) {
            VhPlan plan = planMapper.selectById(dto.planId());
            if (plan == null || !Integer.valueOf(1).equals(plan.getStatus())) {
                throw BizException.notFound("套餐不存在或已下架");
            }
            order.setKind(KIND_MEMBERSHIP);
            order.setPlanId(plan.getId());
            order.setAutoRenew(Boolean.TRUE.equals(dto.autoRenew()) ? 1 : 0);
            // 金额以服务端商品为准：客户端传什么金额都不采纳
            order.setAmountYuan(plan.getPrice());
        } else if (dto.creditOrder()) {
            int amount = dto.amountYuan() == null ? 0 : dto.amountYuan();
            if (amount < MIN_PURCHASE_YUAN) {
                throw new BizException("最低购买 " + MIN_PURCHASE_YUAN + " 元");
            }
            order.setKind(KIND_CREDIT);
            order.setAmountYuan(BigDecimal.valueOf(amount));
            order.setCredits(amount * CREDITS_PER_YUAN);
        } else {
            throw new BizException("不支持的订单类型");
        }

        save(order);
        return order;
    }

    @Override
    @Transactional
    public boolean handleAlipayNotify(Map<String, String> params) {
        AlipayService.AlipayNotify notify = alipayService.verifyNotify(params);
        if (notify == null) {
            return false;
        }

        VhOrder order = getOne(Wrappers.<VhOrder>lambdaQuery()
            .eq(VhOrder::getOrderNo, notify.orderNo()), false);
        if (order == null) {
            // 不是我们发的订单：不发货，但也不用让渠道重试（重试也不会变成我们的）
            log.warn("支付宝通知指向未知订单: {}", notify.orderNo());
            return true;
        }

        // 金额必须与本地订单一致：防止「改低金额付成功」这类篡改
        BigDecimal notified = new BigDecimal(notify.totalAmount()).setScale(2, BigDecimal.ROUND_HALF_UP);
        if (order.getAmountYuan().setScale(2, BigDecimal.ROUND_HALF_UP).compareTo(notified) != 0) {
            log.error("支付宝通知金额与订单不一致: orderNo={} 本地={} 通知={}",
                notify.orderNo(), order.getAmountYuan(), notified);
            return false;
        }

        // 仅这两种状态算支付成功；WAIT_BUYER_PAY / TRADE_CLOSED 都不算
        boolean success = "TRADE_SUCCESS".equals(notify.tradeStatus())
            || "TRADE_FINISHED".equals(notify.tradeStatus());
        if (!success) {
            log.info("支付宝通知非成功状态: orderNo={} status={}", notify.orderNo(), notify.tradeStatus());
            return true;
        }

        return fulfill(order, notify.tradeNo(), notify.buyerId());
    }

    @Override
    @Transactional
    public boolean handleWechatNotify(WechatTransaction transaction) {
        if (transaction == null || transaction.orderNo() == null) {
            return false;
        }
        VhOrder order = getOne(Wrappers.<VhOrder>lambdaQuery()
            .eq(VhOrder::getOrderNo, transaction.orderNo()), false);
        if (order == null) {
            // 不是我们发的订单：不发货，但也不用让渠道重试（重试也不会变成我们的）
            log.warn("微信通知指向未知订单: {}", transaction.orderNo());
            return true;
        }

        // 金额必须与本地订单一致：防止「改低金额付成功」这类篡改（微信金额单位是分）
        long expectedFen = order.getAmountYuan().movePointRight(2)
            .setScale(0, java.math.RoundingMode.HALF_UP).longValueExact();
        if (transaction.totalFen() != expectedFen) {
            log.error("微信通知金额与订单不一致: orderNo={} 本地={}分 通知={}分",
                transaction.orderNo(), expectedFen, transaction.totalFen());
            return false;
        }
        return fulfill(order, transaction.transactionId(), transaction.payerOpenid());
    }

    @Override
    public List<OrderVO> mine(Long userId) {
        List<VhOrder> orders = list(Wrappers.<VhOrder>lambdaQuery()
            .eq(VhOrder::getUserId, userId)
            .orderByDesc(VhOrder::getCreateTime)
            .orderByDesc(VhOrder::getId)
            .last("LIMIT 20"));
        for (VhOrder order : orders) {
            refreshIfStale(order);
        }
        return orders.stream().map(OrderVO::of).toList();
    }

    @Override
    public OrderVO getForUser(Long userId, String orderNo) {
        VhOrder order = getOne(Wrappers.<VhOrder>lambdaQuery()
            .eq(VhOrder::getOrderNo, orderNo)
            .eq(VhOrder::getUserId, userId), false);
        if (order == null) {
            throw BizException.notFound("订单不存在");
        }
        refreshIfStale(order);
        return OrderVO.of(order);
    }

    @Override
    public void closeIfExpired(VhOrder order) {
        if (!STATUS_PENDING.equals(order.getStatus())) {
            return;
        }
        if (order.getCreateTime() == null
            || Instant.now().minus(ORDER_TTL).isBefore(toInstant(order.getCreateTime()))) {
            return;
        }
        update(Wrappers.<VhOrder>lambdaUpdate()
            .eq(VhOrder::getId, order.getId())
            .eq(VhOrder::getStatus, STATUS_PENDING)
            .set(VhOrder::getStatus, STATUS_CLOSED));
    }

    /**
     * 发货：状态闸门 + 权益发放。
     *
     * @return true 表示这次调用完成了发货（或早已完成），可以回 success
     */
    private boolean fulfill(VhOrder order, String tradeNo, String buyerId) {
        // 先抢状态闸门：只有 pending -> paid 这一跳能拿到发货权，重放请求在这里被挡掉
        boolean claimed = update(Wrappers.<VhOrder>lambdaUpdate()
            .eq(VhOrder::getId, order.getId())
            .eq(VhOrder::getStatus, STATUS_PENDING)
            .set(VhOrder::getStatus, STATUS_PAID)
            .set(VhOrder::getTradeNo, tradeNo)
            .set(VhOrder::getPaidAt, new Date()));
        if (!claimed) {
            // 已经是 paid/closed：说明发货已经发生过（或正在发生），直接认账
            log.info("订单已处理过，跳过重复发货: orderNo={}", order.getOrderNo());
            return true;
        }

        if (KIND_MEMBERSHIP.equals(order.getKind())) {
            membershipService.subscribe(order.getUserId(), order.getPlanId(),
                Integer.valueOf(1).equals(order.getAutoRenew()));
            log.info("会员发货完成: orderNo={} userId={} planId={}", order.getOrderNo(), order.getUserId(),
                order.getPlanId());
        } else {
            agentCreditService.purchase(order.getUserId(), order.getAmountYuan().intValue());
            log.info("额度发货完成: orderNo={} userId={} credits={}", order.getOrderNo(), order.getUserId(),
                order.getCredits());
        }
        return true;
    }

    /**
     * pending 订单的主动查询兜底：异步通知可能丢（网络、渠道重试上限），
     * 前端轮询时顺手查一次渠道，把「用户已付但系统不知道」的窗口压到最小。
     */
    private void refreshIfStale(VhOrder order) {
        if (!STATUS_PENDING.equals(order.getStatus()) || order.getCreateTime() == null) {
            return;
        }
        Instant createdAt = toInstant(order.getCreateTime());
        Instant now = Instant.now();
        if (now.minus(QUERY_MIN_AGE).isBefore(createdAt)) {
            return; // 刚下单，还没到通知可能丢失的时候
        }
        Instant last = lastQueryAt.get(order.getOrderNo());
        if (last != null && now.minus(QUERY_THROTTLE).isBefore(last)) {
            return; // 10 秒内问过了
        }
        lastQueryAt.put(order.getOrderNo(), now);

        // 按下单渠道查对应平台：渠道下单时就定了，混查既查不到也浪费配额
        if ("wechat".equals(order.getChannel())) {
            String state = wechatPayService.queryTradeState(order.getOrderNo());
            if ("SUCCESS".equals(state)) {
                log.info("主动查询发现已支付，补发货: orderNo={} channel=wechat", order.getOrderNo());
                fulfill(order, null, null);
            } else if ("CLOSED".equals(state) || "REVOKED".equals(state) || "PAYERROR".equals(state)) {
                closeIfExpired(order);
            }
            return;
        }

        String status = alipayService.queryTradeStatus(order.getOrderNo());
        if (status == null) {
            return;
        }
        if ("TRADE_SUCCESS".equals(status) || "TRADE_FINISHED".equals(status)) {
            // 查到了成功但没收过通知：按查到的结果补一次发货（状态闸门保证不重复）
            log.info("主动查询发现已支付，补发货: orderNo={} status={}", order.getOrderNo(), status);
            fulfill(order, null, null);
            return;
        }
        if ("TRADE_CLOSED".equals(status)) {
            closeIfExpired(order);
        }
    }

    private static Instant toInstant(Date date) {
        return Instant.ofEpochMilli(date.getTime());
    }

    /** 订单号：日期 + 随机，不带用户信息，也不带密钥素材 */
    private String newOrderNo() {
        String time = new java.text.SimpleDateFormat("yyyyMMddHHmmss").format(new Date());
        int suffix = random.nextInt(90000) + 10000;
        return "LV" + time + suffix;
    }
}
