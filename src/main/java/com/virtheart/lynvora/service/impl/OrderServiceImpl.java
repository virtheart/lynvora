package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.order.OrderTimeout;
import com.virtheart.lynvora.core.order.PaymentTimes;
import com.virtheart.lynvora.entity.VhOrder;
import com.virtheart.lynvora.entity.VhPlan;
import com.virtheart.lynvora.entity.VhUser;
import com.virtheart.lynvora.entity.dto.CreateOrderDTO;
import com.virtheart.lynvora.entity.vo.MembershipVO;
import com.virtheart.lynvora.entity.vo.OrderVO;
import com.virtheart.lynvora.entity.vo.PayChannelVO;
import com.virtheart.lynvora.mapper.VhOrderMapper;
import com.virtheart.lynvora.mapper.VhPlanMapper;
import com.virtheart.lynvora.mapper.VhUserMapper;
import com.virtheart.lynvora.service.AgentCreditService;
import com.virtheart.lynvora.service.AlipayService;
import com.virtheart.lynvora.service.MailService;
import com.virtheart.lynvora.service.MembershipService;
import com.virtheart.lynvora.service.OrderService;
import com.virtheart.lynvora.service.PartnerService;
import com.virtheart.lynvora.service.SmsService;
import com.virtheart.lynvora.service.VhPayChannelService;
import com.virtheart.lynvora.service.WechatPayService;
import com.virtheart.lynvora.service.WechatPayService.WechatTransaction;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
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

    private static final String CHANNEL_MANUAL = "manual";
    private static final String CHANNEL_GIFT = "gift";

    /** 购买比例与最低价与 AgentCreditService 保持一致（10 元 = 1000 Credits） */
    private static final int CREDITS_PER_YUAN = 100;
    private static final int MIN_PURCHASE_YUAN = 1;

    /** 主动查询兜底的节流：同一订单 10 秒内最多问一次渠道 */
    private static final Duration QUERY_THROTTLE = Duration.ofSeconds(10);
    private static final Duration QUERY_MIN_AGE = Duration.ofSeconds(15);

    /** 重复下单的去重窗口：同一用户 + 渠道 + 商品，2 分钟内复用同一张待支付单 */
    private static final Duration DEDUPE_WINDOW = Duration.ofMinutes(2);

    private final VhPlanMapper planMapper;
    private final VhUserMapper userMapper;
    private final MembershipService membershipService;
    private final AgentCreditService agentCreditService;
    private final AlipayService alipayService;
    private final WechatPayService wechatPayService;
    private final VhPayChannelService payChannelService;
    private final PartnerService partnerService;
    private final MailService mailService;
    private final SmsService smsService;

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
            order.setRenewRemind(Boolean.TRUE.equals(dto.renewRemind()) ? 1 : 0);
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

        // 幂等：双击、网络重试会重复调这个接口。2 分钟内同渠道同商品的待支付单直接复用，
        // 支付凭据（支付宝表单 / 微信 code_url）每次请求重新生成，不影响付款
        VhOrder reusable = findReusable(userId, order);
        if (reusable != null) {
            log.info("复用待支付订单: userId={} orderNo={}", userId, reusable.getOrderNo());
            return reusable;
        }

        // 显式写入：渠道的 time_expire 按下单时刻推导，不能依赖库默认值（内存里还是 null，
        // 会把「支付时刻 + 24h」写进渠道，和本地关单口径错开）
        Date now = new Date();
        order.setCreateTime(now);
        order.setUpdateTime(now);
        save(order);
        return order;
    }

    /** 找到窗口内可复用的待支付单：同用户、同渠道、同类型、同套餐、同金额 */
    private VhOrder findReusable(Long userId, VhOrder candidate) {
        return getOne(Wrappers.<VhOrder>lambdaQuery()
            .eq(VhOrder::getUserId, userId)
            .eq(VhOrder::getStatus, STATUS_PENDING)
            .eq(VhOrder::getChannel, candidate.getChannel())
            .eq(VhOrder::getKind, candidate.getKind())
            .eq(candidate.getPlanId() != null, VhOrder::getPlanId, candidate.getPlanId())
            .eq(VhOrder::getAmountYuan, candidate.getAmountYuan())
            .isNull(VhOrder::getPayAnomaly)
            .gt(VhOrder::getCreateTime, Date.from(Instant.now().minus(DEDUPE_WINDOW)))
            .orderByDesc(VhOrder::getId)
            .last("LIMIT 1"), false);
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
        BigDecimal notified;
        try {
            notified = new BigDecimal(notify.totalAmount()).setScale(2, BigDecimal.ROUND_HALF_UP);
        } catch (NumberFormatException ex) {
            markPayAnomaly(order, "支付宝通知金额无法解析: " + notify.totalAmount());
            log.error("支付宝通知金额无法解析: orderNo={} value={}", notify.orderNo(),
                notify.totalAmount());
            return true;
        }
        if (order.getAmountYuan().setScale(2, BigDecimal.ROUND_HALF_UP).compareTo(notified) != 0) {
            // 验签通过说明通知是真的、钱可能真扣了：不发货，但异常要落在订单上。
            // 返回 true 让渠道停止重试——金额不符重试多少次都一样，交给人工核对
            markPayAnomaly(order, "支付宝通知金额 " + notified.toPlainString()
                + " 与订单 " + order.getAmountYuan().toPlainString() + " 不一致");
            log.error("支付宝通知金额与订单不一致: orderNo={} 本地={} 通知={} tradeNo={}",
                notify.orderNo(), order.getAmountYuan(), notified, notify.tradeNo());
            return true;
        }

        // 仅这两种状态算支付成功；WAIT_BUYER_PAY / TRADE_CLOSED 都不算
        boolean success = "TRADE_SUCCESS".equals(notify.tradeStatus())
            || "TRADE_FINISHED".equals(notify.tradeStatus());
        if (!success) {
            log.info("支付宝通知非成功状态: orderNo={} status={}", notify.orderNo(), notify.tradeStatus());
            return true;
        }

        return fulfill(order, notify.tradeNo(), alipayTime(notify.gmtPayment()));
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
            markPayAnomaly(order, "微信通知金额 " + transaction.totalFen() + " 分与订单 "
                + expectedFen + " 分不一致");
            log.error("微信通知金额与订单不一致: orderNo={} 本地={}分 通知={}分",
                transaction.orderNo(), expectedFen, transaction.totalFen());
            return true;
        }
        return fulfill(order, transaction.transactionId(), wechatTime(transaction.successTime()));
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
    @Transactional
    public boolean markOfflinePaid(String orderNo, String tradeNo, Date paidAt) {
        VhOrder order = getOne(Wrappers.<VhOrder>lambdaQuery()
            .eq(VhOrder::getOrderNo, orderNo), false);
        if (order == null) {
            throw BizException.notFound("订单不存在");
        }
        if (!CHANNEL_MANUAL.equals(order.getChannel()) && !CHANNEL_GIFT.equals(order.getChannel())) {
            throw new BizException(409, "在线支付订单只能由渠道回调发货");
        }
        return fulfill(order, tradeNo, paidAt);
    }

    @Override
    public int closeExpired() {
        Instant deadline = Instant.now().minus(OrderTimeout.TTL);
        List<VhOrder> batch = list(Wrappers.<VhOrder>lambdaQuery()
            .eq(VhOrder::getStatus, STATUS_PENDING)
            .lt(VhOrder::getCreateTime, Date.from(deadline))
            .orderByAsc(VhOrder::getCreateTime)
            // 每批 50：关单前要逐单查渠道，批量太大时一次慢查询会占满调度线程
            .last("LIMIT 50"));
        int closed = 0;
        for (VhOrder order : batch) {
            // 24 小时窗口里可能压着「已付款、通知还没到」的单：先问渠道，已付就补发货
            if (Boolean.TRUE.equals(paidAtChannel(order))) {
                log.info("关单前查到已支付，补发货: orderNo={}", order.getOrderNo());
                fulfill(order, null, null);
                continue;
            }
            if (closeIfExpired(order)) {
                closed++;
            }
        }
        if (!batch.isEmpty()) {
            log.info("超时关单扫描: 命中={} 实际关闭={}", batch.size(), closed);
        }
        return closed;
    }

    /**
     * 把超过 24 小时仍是 pending 的单置为 closed。
     *
     * @return 本次是否真的关掉了（并发下可能已被支付、或已被别的线程关掉）
     */
    private boolean closeIfExpired(VhOrder order) {
        if (!STATUS_PENDING.equals(order.getStatus()) || order.getCreateTime() == null) {
            return false;
        }
        if (Instant.now().isBefore(OrderTimeout.expireAt(order.getCreateTime()))) {
            return false;
        }
        boolean changed = update(Wrappers.<VhOrder>lambdaUpdate()
            .eq(VhOrder::getId, order.getId())
            .eq(VhOrder::getStatus, STATUS_PENDING)
            .set(VhOrder::getStatus, STATUS_CLOSED)
            .set(VhOrder::getCloseAt, new Date()));
        if (changed) {
            lastQueryAt.remove(order.getOrderNo());
            log.info("超时关单: orderNo={} createTime={}", order.getOrderNo(), order.getCreateTime());
        }
        return changed;
    }

    /**
     * 发货：状态闸门 + 权益发放。
     *
     * @param paidAt 渠道记录的支付成功时间；为空时按入账时刻
     * @return true 表示这次调用完成了发货（或早已完成），可以回 success
     */
    private boolean fulfill(VhOrder order, String tradeNo, Date paidAt) {
        // 打上异常标记的单不自动发货：金额对不上时发权益等于白送
        if (order.getPayAnomaly() != null) {
            log.error("订单存在支付异常，拒绝自动发货: orderNo={} anomaly={}",
                order.getOrderNo(), order.getPayAnomaly());
            return true;
        }
        Date now = new Date();
        Date actualPaidAt = paidAt == null ? now : paidAt;
        // 赠送没有支付行为：paid_at 保持为空，避免被营收/流水按「支付成功」统计；
        // 会员有效期仍按 actualPaidAt 起算，与订单创建同刻
        boolean gift = CHANNEL_GIFT.equals(order.getChannel());
        // 先抢状态闸门：只有 pending -> paid 这一跳能拿到发货权，重放请求在这里被挡掉
        boolean claimed = update(Wrappers.<VhOrder>lambdaUpdate()
            .eq(VhOrder::getId, order.getId())
            .eq(VhOrder::getStatus, STATUS_PENDING)
            .set(VhOrder::getStatus, STATUS_PAID)
            .set(VhOrder::getTradeNo, tradeNo)
            .set(VhOrder::getPaidAt, gift ? null : actualPaidAt));
        if (!claimed) {
            return reopenIfClosed(order, tradeNo, actualPaidAt);
        }
        grant(order, actualPaidAt);
        return true;
    }

    /**
     * 抢闸失败时的分支：已支付说明发货发生过，直接认账；
     * 若订单是被超时关掉的，支付成功就证明「未支付」这个前提不成立——恢复为已支付并补发货。
     * 钱已经到账，留在 closed 会造成账实不符，用户也会付了钱拿不到权益。
     */
    private boolean reopenIfClosed(VhOrder order, String tradeNo, Date now) {
        VhOrder latest = getById(order.getId());
        if (latest == null || !STATUS_CLOSED.equals(latest.getStatus())) {
            log.info("订单已处理过，跳过重复发货: orderNo={} status={}",
                order.getOrderNo(), latest == null ? "missing" : latest.getStatus());
            return true;
        }
        boolean reopened = update(Wrappers.<VhOrder>lambdaUpdate()
            .eq(VhOrder::getId, order.getId())
            .eq(VhOrder::getStatus, STATUS_CLOSED)
            .set(VhOrder::getStatus, STATUS_PAID)
            .set(VhOrder::getTradeNo, tradeNo)
            .set(VhOrder::getPaidAt, now));
        if (!reopened) {
            // 并发回调已经恢复过并发了货
            return true;
        }
        log.warn("订单已关单但收到支付成功，恢复为已支付并发货: orderNo={} closeAt={}",
            order.getOrderNo(), latest.getCloseAt());
        grant(order, now);
        return true;
    }

    /** 权益发放：状态已经落到 paid，这里只做业务，不再判状态 */
    private void grant(VhOrder order, Date paidAt) {
        lastQueryAt.remove(order.getOrderNo());
        boolean gift = CHANNEL_GIFT.equals(order.getChannel());
        if (KIND_MEMBERSHIP.equals(order.getKind())) {
            MembershipVO membership;
            if (gift) {
                // 赠送不覆盖用户已选的到期提醒，新开通默认关闭
                membership = membershipService.grant(order.getUserId(), order.getPlanId(),
                    order.getOrderNo());
            } else if (CHANNEL_MANUAL.equals(order.getChannel())) {
                // 后台线下开通：操作员看不到也不该替用户改提醒选择
                membership = membershipService.subscribe(order.getUserId(), order.getPlanId(), null);
            } else {
                membership = membershipService.subscribe(order.getUserId(), order.getPlanId(),
                    Integer.valueOf(1).equals(order.getRenewRemind()));
            }
            // 推广佣金只对真实收款计：赠送订单金额为 0，也不该产生佣金行
            if (!gift) {
                try {
                    partnerService.recordMembershipCommission(order);
                } catch (Exception ex) {
                    log.warn("推广佣金入账失败: orderNo={} cause={}", order.getOrderNo(), ex.getMessage());
                }
            }
            log.info("会员发货完成: orderNo={} userId={} planId={} paidAt={} gift={}",
                order.getOrderNo(), order.getUserId(), order.getPlanId(), paidAt, gift);
            notifyGranted(order, membership == null ? null : membership.planName(),
                membership == null ? paidAt : membership.endTime(), null);
        } else {
            if (gift) {
                agentCreditService.gift(order.getUserId(), order.getCredits(), order.getOrderNo());
            } else {
                agentCreditService.purchase(order.getUserId(), order.getAmountYuan().intValue(),
                    order.getOrderNo());
            }
            int balance = agentCreditService.balance(order.getUserId());
            log.info("额度发货完成: orderNo={} userId={} credits={} paidAt={} gift={}",
                order.getOrderNo(), order.getUserId(), order.getCredits(), paidAt, gift);
            notifyGranted(order, null, null, balance);
        }
    }

    /**
     * 到账后的外部通知：站内信由会员/额度服务负责，这里补邮件与短信。
     *
     * <p>只发给已绑定邮箱/手机号的用户。邮件不按条计费，管理员赠送也发；
     * 短信按条计费，只有真实收款（在线支付、线下收款）才发。失败由 sendQuietly 记日志。
     */
    private void notifyGranted(VhOrder order, String planName, Date endTime, Integer balance) {
        boolean gift = CHANNEL_GIFT.equals(order.getChannel());
        VhUser user = userMapper.selectById(order.getUserId());
        if (user == null) {
            return;
        }
        boolean hasEmail = user.getEmail() != null && !user.getEmail().isBlank();
        boolean hasPhone = user.getPhone() != null && !user.getPhone().isBlank();
        if (KIND_MEMBERSHIP.equals(order.getKind())) {
            String name = planName == null ? "会员" : planName;
            String deadline = new SimpleDateFormat("yyyy-MM-dd").format(endTime);
            if (hasEmail) {
                mailService.sendQuietly(user.getEmail(), "benefit_granted", Map.of(
                    "nickname", nicknameOf(user),
                    "benefitTitle", gift ? "平台赠送的会员已到账" : "会员已开通",
                    "benefitDetail", "套餐：" + name + "；有效期至 " + deadline + "。"));
            }
            if (!gift && hasPhone) {
                smsService.sendNoticeQuietly(user.getPhone(), "membership_activated",
                    Map.of("planName", name, "endTime", deadline), user.getId());
            }
            return;
        }
        if (hasEmail) {
            mailService.sendQuietly(user.getEmail(), "benefit_granted", Map.of(
                "nickname", nicknameOf(user),
                "benefitTitle", gift ? "平台赠送的 Agent 额度已到账" : "Agent 额度已到账",
                "benefitDetail", "本次到账 " + order.getCredits() + " Credits，当前余额 " + balance
                    + " Credits。"));
        }
        if (!gift && hasPhone) {
            smsService.sendNoticeQuietly(user.getPhone(), "credit_purchased",
                Map.of("credits", String.valueOf(order.getCredits()),
                    "balance", String.valueOf(balance)), user.getId());
        }
    }

    private static String nicknameOf(VhUser user) {
        return user.getNickname() == null || user.getNickname().isBlank()
            ? "同学" : user.getNickname();
    }

    /** 问一次渠道：true 已支付 / false 明确未支付 / null 查不到（网络、配置或渠道异常） */
    private Boolean paidAtChannel(VhOrder order) {
        // 线下收款与赠送没有渠道可查：返回 null 交给超时关单，避免误打支付宝接口
        if (!"wechat".equals(order.getChannel()) && !"alipay".equals(order.getChannel())) {
            return null;
        }
        if ("wechat".equals(order.getChannel())) {
            String state = wechatPayService.queryTradeState(order.getOrderNo());
            return state == null ? null : "SUCCESS".equals(state);
        }
        String status = alipayService.queryTradeStatus(order.getOrderNo());
        if (status == null) {
            return null;
        }
        return "TRADE_SUCCESS".equals(status) || "TRADE_FINISHED".equals(status);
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

        Boolean paid = paidAtChannel(order);
        if (Boolean.TRUE.equals(paid)) {
            log.info("主动查询发现已支付，补发货: orderNo={}", order.getOrderNo());
            fulfill(order, null, null);
            return;
        }
        // 明确未支付且已过 24 小时：顺手关单，让用户看到的列表是准的（正常由定时任务完成）
        if (Boolean.FALSE.equals(paid)) {
            closeIfExpired(order);
        }
    }

    private static Instant toInstant(Date date) {
        return Instant.ofEpochMilli(date.getTime());
    }

    /** 支付宝 gmt_payment；解析失败按入账时刻，并留一条 warn */
    private static Date alipayTime(String text) {
        Date parsed = PaymentTimes.alipay(text);
        if (parsed == null) {
            if (text != null && !text.isBlank()) {
                log.warn("支付宝支付时间解析失败，按入账时刻记录: {}", text);
            }
            return new Date();
        }
        return parsed;
    }

    /** 微信 success_time；解析失败按入账时刻，并留一条 warn */
    private static Date wechatTime(String text) {
        Date parsed = PaymentTimes.wechat(text);
        if (parsed == null) {
            if (text != null && !text.isBlank()) {
                log.warn("微信支付时间解析失败，按入账时刻记录: {}", text);
            }
            return new Date();
        }
        return parsed;
    }

    /** 验签通过但不敢发货：把原因留在订单上，后台订单列表能直接看到 */
    private void markPayAnomaly(VhOrder order, String note) {
        String text = note.length() > 200 ? note.substring(0, 200) : note;
        update(Wrappers.<VhOrder>lambdaUpdate()
            .eq(VhOrder::getId, order.getId())
            .set(VhOrder::getPayAnomaly, text));
        order.setPayAnomaly(text);
    }

    /** 订单号：日期 + 随机，不带用户信息，也不带密钥素材 */
    private String newOrderNo() {
        String time = new java.text.SimpleDateFormat("yyyyMMddHHmmss").format(new Date());
        int suffix = random.nextInt(90000) + 10000;
        return "LV" + time + suffix;
    }
}
