package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.core.web.Pages;
import com.virtheart.lynvora.entity.VhMembership;
import com.virtheart.lynvora.entity.VhOrder;
import com.virtheart.lynvora.entity.VhOrderRefund;
import com.virtheart.lynvora.entity.VhPlan;
import com.virtheart.lynvora.entity.VhUser;
import com.virtheart.lynvora.entity.dto.GiftGrantDTO;
import com.virtheart.lynvora.entity.dto.ManualGrantDTO;
import com.virtheart.lynvora.entity.vo.AdminOrderVO;
import com.virtheart.lynvora.entity.vo.RefundVO;
import com.virtheart.lynvora.mapper.VhOrderMapper;
import com.virtheart.lynvora.mapper.VhOrderRefundMapper;
import com.virtheart.lynvora.mapper.VhPlanMapper;
import com.virtheart.lynvora.service.AgentCreditService;
import com.virtheart.lynvora.service.AlipayService;
import com.virtheart.lynvora.service.AlipayService.AlipayRefund;
import com.virtheart.lynvora.service.MailService;
import com.virtheart.lynvora.service.MembershipService;
import com.virtheart.lynvora.service.NotificationService;
import com.virtheart.lynvora.service.OrderAdminService;
import com.virtheart.lynvora.service.OrderService;
import com.virtheart.lynvora.service.PartnerService;
import com.virtheart.lynvora.service.SmsService;
import com.virtheart.lynvora.service.VhPayChannelService;
import com.virtheart.lynvora.service.VhUserService;
import com.virtheart.lynvora.service.WechatPayService;
import com.virtheart.lynvora.service.WechatPayService.WechatRefund;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 后台订单运营实现：真实调用渠道退款。
 *
 * <p>退款的状态跳转都用「带原状态条件的 UPDATE」抢闸门：两个运营同时点，只有一个拿到行锁，
 * 另一个看到 409，不会重复退款、重复回收权益或重复冲正佣金。
 *
 * <p>渠道语义差异：支付宝退款是同步的，返回成功即到账；微信返回 PROCESSING 时钱还在路上，
 * 订单停在 refunding，等「同步状态」或定时任务推进。两种情况的权益回收时机一致——
 * 只有确认钱退出去了才回收。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderAdminServiceImpl implements OrderAdminService {

    private static final String PAID = "paid";
    private static final String REFUNDING = "refunding";
    private static final String REFUNDED = "refunded";
    private static final String REVOKED = "revoked";
    private static final String PENDING = "pending";

    private static final String KIND_MEMBERSHIP = "membership";
    private static final String KIND_CREDIT = "credit";

    private static final String CHANNEL_WECHAT = "wechat";
    private static final String CHANNEL_MANUAL = "manual";
    private static final String CHANNEL_GIFT = "gift";

    /** 线下收款额度换算，与 OrderService / AgentCreditService 同源 */
    private static final int CREDITS_PER_YUAN = 100;

    private final SecureRandom random = new SecureRandom();

    private final VhOrderMapper orderMapper;
    private final VhOrderRefundMapper refundMapper;
    private final VhPlanMapper planMapper;
    private final VhUserService userService;
    private final MembershipService membershipService;
    private final AgentCreditService agentCreditService;
    private final PartnerService partnerService;
    private final OrderService orderService;
    private final NotificationService notificationService;
    private final MailService mailService;
    private final SmsService smsService;
    private final AlipayService alipayService;
    private final WechatPayService wechatPayService;
    private final VhPayChannelService payChannelService;

    @Override
    public PageResult<AdminOrderVO> page(String status, String kind, String keyword, long pageNum,
                                         long pageSize) {
        var query = Wrappers.<VhOrder>lambdaQuery()
            .eq(VhOrder::getDeleted, 0)
            .orderByDesc(VhOrder::getCreateTime)
            .orderByDesc(VhOrder::getId);
        if (status != null && !status.isBlank()) {
            query.eq(VhOrder::getStatus, status.trim());
        }
        if (kind != null && !kind.isBlank()) {
            query.eq(VhOrder::getKind, kind.trim());
        }
        String kw = keyword == null ? "" : keyword.trim();
        if (!kw.isBlank()) {
            List<Long> userIds = matchingUserIds(kw);
            query.and(wrapper -> {
                wrapper.like(VhOrder::getOrderNo, kw);
                if (!userIds.isEmpty()) {
                    wrapper.or().in(VhOrder::getUserId, userIds);
                }
            });
        }
        Page<VhOrder> page = new Page<>(Pages.pageNum(pageNum), Pages.pageSize(pageSize));
        var result = orderMapper.selectPage(page, query);
        return PageResult.of(result, assemble(result.getRecords()));
    }

    @Override
    public AdminOrderVO detail(String orderNo) {
        VhOrder order = orderMapper.selectOne(Wrappers.<VhOrder>lambdaQuery()
            .eq(VhOrder::getOrderNo, orderNo)
            .eq(VhOrder::getDeleted, 0), false);
        if (order == null) {
            throw BizException.notFound("订单不存在");
        }
        return assemble(List.of(order)).get(0);
    }

    @Override
    @Transactional
    public AdminOrderVO grantManual(ManualGrantDTO dto, Long operatorId) {
        VhUser user = requireUser(dto.userId());
        String receiptNo = trim(dto.receiptNo(), 64);
        if (receiptNo == null) {
            throw new BizException("请填写收款凭证号");
        }
        String kind = dto.kind() == null ? "" : dto.kind().trim();
        Date now = new Date();

        VhOrder order = newOrder(user.getId(), kind, CHANNEL_MANUAL, operatorId, now);
        order.setTradeNo(receiptNo);
        order.setRemark(trim(dto.remark(), 255));
        if (KIND_MEMBERSHIP.equals(kind)) {
            VhPlan plan = requirePlan(dto.planId());
            order.setPlanId(plan.getId());
            order.setAmountYuan(plan.getPrice());
        } else if (KIND_CREDIT.equals(kind)) {
            Integer amount = dto.amountYuan();
            if (amount == null || amount < 1) {
                throw new BizException("最低 1 元");
            }
            order.setAmountYuan(BigDecimal.valueOf(amount));
            order.setCredits(amount * CREDITS_PER_YUAN);
        } else {
            throw new BizException("不支持的权益类型");
        }

        try {
            orderMapper.insert(order);
        } catch (DuplicateKeyException ex) {
            // 生成列 manual_receipt_key 的唯一索引：同一张收款凭证只能登记一次
            throw new BizException(409, "该收款凭证号已登记，请核对后重试");
        }
        orderService.markOfflinePaid(order.getOrderNo(), receiptNo, now);
        log.info("线下收款登记: orderNo={} userId={} kind={} amount={} receiptNo={} operator={}",
            order.getOrderNo(), order.getUserId(), kind, order.getAmountYuan(), receiptNo,
            operatorId);
        return detail(order.getOrderNo());
    }

    @Override
    @Transactional
    public AdminOrderVO grantGift(GiftGrantDTO dto, Long operatorId) {
        String requestId = trim(dto.requestId(), 64);
        if (requestId == null) {
            throw new BizException("缺少请求幂等号");
        }
        // 连点两次：第二次直接返回第一次的结果，不重复发货
        VhOrder existing = orderMapper.selectOne(Wrappers.<VhOrder>lambdaQuery()
            .eq(VhOrder::getRequestId, requestId), false);
        if (existing != null) {
            return detail(existing.getOrderNo());
        }

        VhUser user = requireUser(dto.userId());
        String reason = trim(dto.reason(), 255);
        if (reason == null) {
            throw new BizException("请填写赠送原因");
        }
        String kind = dto.kind() == null ? "" : dto.kind().trim();
        Date now = new Date();

        VhOrder order = newOrder(user.getId(), kind, CHANNEL_GIFT, operatorId, now);
        order.setRequestId(requestId);
        order.setRemark(reason);
        order.setAmountYuan(BigDecimal.ZERO);
        if (KIND_MEMBERSHIP.equals(kind)) {
            VhPlan plan = requirePlan(dto.planId());
            order.setPlanId(plan.getId());
        } else if (KIND_CREDIT.equals(kind)) {
            Integer credits = dto.credits();
            if (credits == null || credits < 1) {
                throw new BizException("赠送额度至少 1 Credits");
            }
            order.setCredits(credits);
        } else {
            throw new BizException("不支持的权益类型");
        }

        try {
            orderMapper.insert(order);
        } catch (DuplicateKeyException ex) {
            // 并发提交同一个 requestId：另一个请求已经落单，按幂等返回
            VhOrder latest = orderMapper.selectOne(Wrappers.<VhOrder>lambdaQuery()
                .eq(VhOrder::getRequestId, requestId), false);
            if (latest != null) {
                return detail(latest.getOrderNo());
            }
            throw new BizException(409, "赠送请求冲突，请刷新后重试");
        }
        orderService.markOfflinePaid(order.getOrderNo(), null, null);
        log.info("平台赠送: orderNo={} userId={} kind={} credits={} planId={} operator={}",
            order.getOrderNo(), order.getUserId(), kind, order.getCredits(), order.getPlanId(),
            operatorId);
        return detail(order.getOrderNo());
    }

    @Override
    @Transactional
    public AdminOrderVO revokeGift(String orderNo, String reason, Long operatorId) {
        VhOrder order = orderMapper.selectOne(Wrappers.<VhOrder>lambdaQuery()
            .eq(VhOrder::getOrderNo, orderNo), false);
        if (order == null) {
            throw BizException.notFound("订单不存在");
        }
        if (!CHANNEL_GIFT.equals(order.getChannel())) {
            throw new BizException(409, "只有赠送订单可以撤销赠送");
        }
        if (!PAID.equals(order.getStatus())) {
            throw new BizException(409, "只有已发放的赠送订单可以撤销");
        }
        String trimmed = trim(reason, 200);
        if (trimmed == null) {
            throw new BizException("请填写撤销原因");
        }
        Date now = new Date();
        int moved = orderMapper.update(null, Wrappers.<VhOrder>lambdaUpdate()
            .eq(VhOrder::getId, order.getId())
            .eq(VhOrder::getStatus, PAID)
            .set(VhOrder::getStatus, REVOKED)
            .set(VhOrder::getRevokeReason, trimmed)
            .set(VhOrder::getRevokeOperator, operatorId)
            .set(VhOrder::getRevokeAt, now));
        if (moved == 0) {
            throw new BizException(409, "订单状态已变化，请刷新");
        }

        revokeBenefits(order, true);
        boolean membership = KIND_MEMBERSHIP.equals(order.getKind());
        notificationService.push(order.getUserId(), membership ? "membership" : "credit",
            "赠送已撤销",
            (membership ? "平台赠送的会员" : "平台赠送的额度") + "已撤销，如有疑问请联系客服。",
            "/benefits", "gift-revoke:" + order.getOrderNo());
        notifyGiftRevoked(order, membership);
        log.info("撤销赠送: orderNo={} userId={} kind={} operator={}", order.getOrderNo(),
            order.getUserId(), order.getKind(), operatorId);
        return detail(order.getOrderNo());
    }

    @Override
    @Transactional
    public RefundVO requestRefund(String orderNo, String reason, Long operatorId) {
        VhOrder order = orderMapper.selectOne(Wrappers.<VhOrder>lambdaQuery()
            .eq(VhOrder::getOrderNo, orderNo), false);
        if (order == null) {
            throw BizException.notFound("订单不存在");
        }
        if (!PAID.equals(order.getStatus())) {
            throw new BizException(409, "只有已支付订单可以退款");
        }
        if (CHANNEL_GIFT.equals(order.getChannel())) {
            throw new BizException(409, "赠送订单不能退款，请使用「撤销赠送」");
        }
        if (reason == null || reason.isBlank()) {
            throw new BizException("请填写退款原因");
        }
        Long processing = refundMapper.selectCount(Wrappers.<VhOrderRefund>lambdaQuery()
            .eq(VhOrderRefund::getOrderNo, orderNo)
            .eq(VhOrderRefund::getStatus, VhOrderRefund.STATUS_PROCESSING));
        if (processing != null && processing > 0) {
            throw new BizException(409, "该订单已有处理中的退款申请");
        }

        String trimmed = reason.trim();
        if (trimmed.length() > 200) {
            trimmed = trimmed.substring(0, 200);
        }
        int claimed = orderMapper.update(null, Wrappers.<VhOrder>lambdaUpdate()
            .eq(VhOrder::getOrderNo, orderNo)
            .eq(VhOrder::getStatus, PAID)
            .set(VhOrder::getStatus, REFUNDING)
            .set(VhOrder::getRefundReason, trimmed));
        if (claimed == 0) {
            throw new BizException(409, "订单状态已变化，请刷新后重试");
        }

        VhOrderRefund refund = newRefund(order, trimmed, operatorId);
        if (CHANNEL_MANUAL.equals(order.getChannel())) {
            // 线下收款没有渠道可调：先记一张处理中的退款单，等运营退回现金后再确认
            refund.setChannelStatus("WAITING_OFFLINE");
            refund.setAttempts(0);
            refundMapper.insert(refund);
            return markPending(refund, ChannelOutcome.pending("WAITING_OFFLINE", null));
        }

        if (!payChannelService.enabled(order.getChannel())) {
            // 渠道没配好时不要改订单状态：直接告诉运营缺什么
            return failFast(orderNo, "支付渠道未启用或参数不完整，请先到「支付配置」补齐");
        }

        refundMapper.insert(refund);

        ChannelOutcome outcome = callChannel(order, refund);
        if (outcome.success()) {
            return finalizeRefund(order, refund, operatorId, outcome.channelStatus(),
                outcome.channelRefundId());
        }
        if (outcome.pending()) {
            return markPending(refund, outcome);
        }
        return markFailed(order, refund, outcome.errorMsg());
    }

    private VhOrderRefund newRefund(VhOrder order, String reason, Long operatorId) {
        VhOrderRefund refund = new VhOrderRefund();
        refund.setRefundNo(newRefundNo());
        refund.setOrderNo(order.getOrderNo());
        refund.setUserId(order.getUserId());
        refund.setAmount(order.getAmountYuan());
        refund.setReason(reason);
        refund.setStatus(VhOrderRefund.STATUS_PROCESSING);
        refund.setRequestOperatorId(operatorId);
        refund.setAttempts(1);
        refund.setChannelTime(new Date());
        return refund;
    }

    @Override
    @Transactional
    public RefundVO syncRefund(String orderNo, Long operatorId) {
        VhOrder order = orderMapper.selectOne(Wrappers.<VhOrder>lambdaQuery()
            .eq(VhOrder::getOrderNo, orderNo), false);
        if (order == null) {
            throw BizException.notFound("订单不存在");
        }
        if (CHANNEL_MANUAL.equals(order.getChannel())) {
            throw new BizException(409, "线下退款没有渠道可同步，请在退回后点「确认已退款」");
        }
        VhOrderRefund refund = findProcessingRefund(orderNo);
        if (refund == null) {
            throw BizException.notFound("没有处理中的退款申请");
        }
        if (CHANNEL_WECHAT.equals(order.getChannel())) {
            WechatRefund result = wechatPayService.queryRefund(refund.getRefundNo());
            log.info("同步微信退款: orderNo={} refundNo={} status={} accepted={}", orderNo,
                refund.getRefundNo(), result.status(), result.accepted());
            if (result.accepted() && "SUCCESS".equals(result.status())) {
                return finalizeRefund(order, refund, operatorId, result.status(), result.refundId());
            }
            if ("CLOSED".equals(result.status()) || "ABNORMAL".equals(result.status())) {
                return markFailed(order, refund, "渠道退款已关闭：" + result.status());
            }
            return markPending(refund, ChannelOutcome.pending(result.status(), result.refundId()));
        }
        String status = alipayService.queryRefundStatus(orderNo, refund.getRefundNo());
        if ("REFUND_SUCCESS".equals(status)) {
            return finalizeRefund(order, refund, operatorId, "SUCCESS", null);
        }
        return markPending(refund, ChannelOutcome.pending(status == null ? "PROCESSING" : status, null));
    }

    @Override
    @Transactional
    public RefundVO confirmRefund(String orderNo, Long operatorId, String channelRefundNo) {
        VhOrder order = orderMapper.selectOne(Wrappers.<VhOrder>lambdaQuery()
            .eq(VhOrder::getOrderNo, orderNo), false);
        if (order == null) {
            throw BizException.notFound("订单不存在");
        }
        VhOrderRefund refund = findProcessingRefund(orderNo);
        if (refund == null) {
            throw BizException.notFound("没有处理中的退款申请");
        }
        if (channelRefundNo != null && !channelRefundNo.isBlank()) {
            refund.setChannelRefundNo(channelRefundNo.trim());
            refundMapper.updateById(refund);
        }
        // 线下收款是对账确认，不是渠道回调；用 OFFLINE 与真正的「渠道查不到、人工确认」区分开
        String channelStatus = CHANNEL_MANUAL.equals(order.getChannel()) ? "OFFLINE" : "MANUAL";
        return finalizeRefund(order, refund, operatorId, channelStatus,
            refund.getChannelRefundId());
    }

    @Override
    @Transactional
    public RefundVO cancelRefund(String orderNo, Long operatorId) {
        VhOrder order = orderMapper.selectOne(Wrappers.<VhOrder>lambdaQuery()
            .eq(VhOrder::getOrderNo, orderNo), false);
        if (order == null) {
            throw BizException.notFound("订单不存在");
        }
        VhOrderRefund refund = findProcessingRefund(orderNo);
        if (refund == null) {
            throw BizException.notFound("没有处理中的退款申请");
        }

        // 撤销前必须问一次渠道：微信退款是异步的，运营看到的「处理中」很可能已经退成功。
        // 直接撤销会把订单改回 paid，用户既拿到退款又保留权益。
        if (CHANNEL_WECHAT.equals(order.getChannel())) {
            WechatRefund result = wechatPayService.queryRefund(refund.getRefundNo());
            if (result.accepted() && "SUCCESS".equals(result.status())) {
                return finalizeRefund(order, refund, operatorId, result.status(), result.refundId());
            }
            if (!"CLOSED".equals(result.status()) && !"ABNORMAL".equals(result.status())) {
                throw new BizException(409, result.status() == null
                    ? "查不到渠道退款状态，请稍后重试「同步状态」"
                    : "渠道仍在退款处理中（" + result.status() + "），不要直接撤销");
            }
        } else if (!CHANNEL_MANUAL.equals(order.getChannel())) {
            String status = alipayService.queryRefundStatus(orderNo, refund.getRefundNo());
            if ("REFUND_SUCCESS".equals(status)) {
                return finalizeRefund(order, refund, operatorId, "SUCCESS", null);
            }
        }

        Date now = new Date();
        int finished = refundMapper.update(null, Wrappers.<VhOrderRefund>lambdaUpdate()
            .eq(VhOrderRefund::getId, refund.getId())
            .eq(VhOrderRefund::getStatus, VhOrderRefund.STATUS_PROCESSING)
            .set(VhOrderRefund::getStatus, VhOrderRefund.STATUS_CANCELLED)
            .set(VhOrderRefund::getConfirmOperatorId, operatorId)
            .set(VhOrderRefund::getFinishTime, now));
        if (finished == 0) {
            throw new BizException(409, "退款单状态已变化，请刷新");
        }
        int moved = orderMapper.update(null, Wrappers.<VhOrder>lambdaUpdate()
            .eq(VhOrder::getOrderNo, orderNo)
            .eq(VhOrder::getStatus, REFUNDING)
            .set(VhOrder::getStatus, PAID));
        if (moved == 0) {
            throw new BizException(409, "订单状态已变化，请刷新");
        }
        refund.setStatus(VhOrderRefund.STATUS_CANCELLED);
        refund.setConfirmOperatorId(operatorId);
        refund.setFinishTime(now);
        log.info("撤销退款申请: orderNo={} operator={}", orderNo, operatorId);
        return RefundVO.of(refund);
    }

    /** 连退款单都不写：渠道配置问题不是一笔真实的退款尝试 */
    private RefundVO failFast(String orderNo, String message) {
        throw new BizException(503, message + "（订单 " + orderNo + " 未变更）");
    }

    /* ===== 渠道 ===== */

    private record ChannelOutcome(boolean success, boolean pending, boolean failed,
                                  String channelStatus, String channelRefundId,
                                  String errorCode, String errorMsg) {

        static ChannelOutcome success(String status, String refundId) {
            return new ChannelOutcome(true, false, false, status, refundId, null, null);
        }

        static ChannelOutcome pending(String status, String refundId) {
            return new ChannelOutcome(false, true, false, status, refundId, null, null);
        }

        static ChannelOutcome failed(String code, String message) {
            return new ChannelOutcome(false, false, true, null, null, code, message);
        }
    }

    private ChannelOutcome callChannel(VhOrder order, VhOrderRefund refund) {
        try {
            if (CHANNEL_WECHAT.equals(order.getChannel())) {
                WechatRefund result = wechatPayService.refund(order, refund.getRefundNo(),
                    refund.getAmount(), refund.getReason());
                if (!result.accepted()) {
                    return ChannelOutcome.failed(result.errorCode(),
                        result.errorMsg() == null ? "微信退款未受理" : result.errorMsg());
                }
                return "SUCCESS".equals(result.status())
                    ? ChannelOutcome.success(result.status(), result.refundId())
                    : ChannelOutcome.pending(result.status(), result.refundId());
            }
            AlipayRefund result = alipayService.refund(order, refund.getRefundNo(),
                refund.getAmount(), refund.getReason());
            if (!result.success()) {
                return ChannelOutcome.failed(result.errorCode(),
                    result.errorMsg() == null ? "支付宝退款失败" : result.errorMsg());
            }
            // 支付宝同步退款：code=10000 即受理成功；fundChange=N 是同一笔重复请求，同样算成功
            return ChannelOutcome.success("SUCCESS", null);
        } catch (BizException ex) {
            return ChannelOutcome.failed("CHANNEL_ERROR", ex.getMessage());
        } catch (Exception ex) {
            log.error("调用渠道退款异常: orderNo={} refundNo={} msg={}", order.getOrderNo(),
                refund.getRefundNo(), ex.getMessage(), ex);
            return ChannelOutcome.failed("CLIENT_ERROR", "退款请求未发出，请稍后重试");
        }
    }

    private RefundVO markPending(VhOrderRefund refund, ChannelOutcome outcome) {
        refundMapper.update(null, Wrappers.<VhOrderRefund>lambdaUpdate()
            .eq(VhOrderRefund::getId, refund.getId())
            .eq(VhOrderRefund::getStatus, VhOrderRefund.STATUS_PROCESSING)
            .set(VhOrderRefund::getChannelStatus, outcome.channelStatus())
            .set(VhOrderRefund::getChannelRefundId, outcome.channelRefundId())
            .set(VhOrderRefund::getChannelTime, new Date())
            .set(VhOrderRefund::getErrorMsg, null));
        VhOrderRefund latest = refundMapper.selectById(refund.getId());
        log.info("退款处理中: refundNo={} channelStatus={}", refund.getRefundNo(),
            outcome.channelStatus());
        return RefundVO.of(latest == null ? refund : latest);
    }

    /** 渠道明确失败：退款单留档 failed，订单回到 paid，允许稍后重试 */
    private RefundVO markFailed(VhOrder order, VhOrderRefund refund, String message) {
        Date now = new Date();
        String reason = message == null ? "渠道退款失败" : message;
        if (reason.length() > 200) {
            reason = reason.substring(0, 200);
        }
        refundMapper.update(null, Wrappers.<VhOrderRefund>lambdaUpdate()
            .eq(VhOrderRefund::getId, refund.getId())
            .eq(VhOrderRefund::getStatus, VhOrderRefund.STATUS_PROCESSING)
            .set(VhOrderRefund::getStatus, VhOrderRefund.STATUS_FAILED)
            .set(VhOrderRefund::getErrorMsg, reason)
            .set(VhOrderRefund::getChannelTime, now)
            .set(VhOrderRefund::getFinishTime, now));
        orderMapper.update(null, Wrappers.<VhOrder>lambdaUpdate()
            .eq(VhOrder::getOrderNo, order.getOrderNo())
            .eq(VhOrder::getStatus, REFUNDING)
            .set(VhOrder::getStatus, PAID));
        VhOrderRefund latest = refundMapper.selectById(refund.getId());
        log.warn("退款失败: orderNo={} refundNo={} reason={}", order.getOrderNo(),
            refund.getRefundNo(), reason);
        return RefundVO.of(latest == null ? refund : latest);
    }

    /** 钱确实退出去了：退款单 success、订单 refunded，然后回收权益与冲正佣金 */
    private RefundVO finalizeRefund(VhOrder order, VhOrderRefund refund, Long operatorId,
                                    String channelStatus, String channelRefundId) {
        Date now = new Date();
        int finished = refundMapper.update(null, Wrappers.<VhOrderRefund>lambdaUpdate()
            .eq(VhOrderRefund::getId, refund.getId())
            .eq(VhOrderRefund::getStatus, VhOrderRefund.STATUS_PROCESSING)
            .set(VhOrderRefund::getStatus, VhOrderRefund.STATUS_SUCCESS)
            .set(VhOrderRefund::getChannelStatus, channelStatus)
            .set(VhOrderRefund::getChannelRefundId, channelRefundId)
            .set(VhOrderRefund::getChannelTime, now)
            .set(VhOrderRefund::getErrorMsg, null)
            .set(VhOrderRefund::getConfirmOperatorId, operatorId)
            .set(VhOrderRefund::getFinishTime, now));
        if (finished == 0) {
            VhOrderRefund latest = refundMapper.selectById(refund.getId());
            if (latest != null && VhOrderRefund.STATUS_SUCCESS.equals(latest.getStatus())) {
                return RefundVO.of(latest);
            }
            throw new BizException(409, "退款单状态已变化，请刷新");
        }
        int moved = orderMapper.update(null, Wrappers.<VhOrder>lambdaUpdate()
            .eq(VhOrder::getOrderNo, order.getOrderNo())
            .eq(VhOrder::getStatus, REFUNDING)
            .set(VhOrder::getStatus, REFUNDED)
            .set(VhOrder::getRefundAmount, refund.getAmount())
            .set(VhOrder::getRefundAt, now)
            .set(VhOrder::getRefundOperator, operatorId));
        if (moved == 0) {
            throw new BizException(409, "订单状态已变化，请刷新");
        }

        revokeBenefits(order, false);
        partnerService.reverseCommission(order.getOrderNo(), "订单退款 " + order.getOrderNo());
        notifyRefunded(order, refund);
        log.info("退款完成: orderNo={} refundNo={} amount={} channelStatus={} operator={}",
            order.getOrderNo(), refund.getRefundNo(), refund.getAmount(), channelStatus, operatorId);

        VhOrderRefund latest = refundMapper.selectById(refund.getId());
        return RefundVO.of(latest == null ? refund : latest);
    }

    private VhOrderRefund findProcessingRefund(String orderNo) {
        return refundMapper.selectOne(Wrappers.<VhOrderRefund>lambdaQuery()
            .eq(VhOrderRefund::getOrderNo, orderNo)
            .eq(VhOrderRefund::getStatus, VhOrderRefund.STATUS_PROCESSING)
            .orderByDesc(VhOrderRefund::getId)
            .last("LIMIT 1"), false);
    }

    /* ===== 权益回收 ===== */

    private void revokeBenefits(VhOrder order, boolean gift) {
        if (KIND_MEMBERSHIP.equals(order.getKind())) {
            revokeMembership(order);
            return;
        }
        if (KIND_CREDIT.equals(order.getKind()) && order.getCredits() != null) {
            if (gift) {
                agentCreditService.revokeGift(order.getUserId(), order.getCredits(),
                    order.getOrderNo());
            } else {
                agentCreditService.refund(order.getUserId(), order.getCredits(),
                    order.getOrderNo());
            }
        }
    }

    /**
     * 会员退款：按这笔订单对应套餐的月数把到期时间往前挪。
     *
     * <p>用户可能已经续费过，所以从「当前到期时间」扣而不是改回下单前——这样无论中间续了几次，
     * 折算口径都是「少买这一份」。扣完已经早于现在就把会员置为失效。
     */
    private void revokeMembership(VhOrder order) {
        VhMembership membership = membershipService.getOne(Wrappers.<VhMembership>lambdaQuery()
            .eq(VhMembership::getUserId, order.getUserId()), false);
        if (membership == null || membership.getStatus() == null || membership.getStatus() != 1
            || membership.getEndTime() == null) {
            return;
        }
        VhPlan plan = order.getPlanId() == null ? null : planMapper.selectById(order.getPlanId());
        int months = plan == null || plan.getPeriodMonths() == null ? 12 : plan.getPeriodMonths();
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(membership.getEndTime());
        calendar.add(Calendar.MONTH, -months);
        Date newEnd = calendar.getTime();
        int status = newEnd.after(new Date()) ? 1 : 0;
        membershipService.update(Wrappers.<VhMembership>lambdaUpdate()
            .eq(VhMembership::getId, membership.getId())
            .set(VhMembership::getEndTime, newEnd)
            .set(VhMembership::getStatus, status));
        log.info("会员退款回退: userId={} months=-{} newEnd={} status={}", order.getUserId(),
            months, newEnd, status);
    }

    /* ===== 通知 ===== */

    /**
     * 退款完成通知：站内信必发，邮件与短信只在用户已绑定邮箱/手机号时发。
     *
     * <p>短信按条计费，但退款是用户权益被收回的坏消息——漏一条用户就会来问，所以照发。
     */
    private void notifyRefunded(VhOrder order, VhOrderRefund refund) {
        VhUser user = userService.getById(order.getUserId());
        if (user == null) {
            return;
        }
        boolean membership = KIND_MEMBERSHIP.equals(order.getKind());
        String amount = order.getAmountYuan() == null ? "0" : order.getAmountYuan().toPlainString();
        String detail = membership
            ? "订单号 " + order.getOrderNo() + "；退款金额 ¥" + amount + "；会员有效期已相应调整。"
            : "订单号 " + order.getOrderNo() + "；退款金额 ¥" + amount + "；" + order.getCredits()
                + " Credits 已冲正，当前余额 " + agentCreditService.balance(order.getUserId())
                + " Credits。";
        notificationService.push(order.getUserId(), membership ? "membership" : "credit",
            "退款已完成", detail, "/benefits", "refund:" + refund.getRefundNo());
        if (hasText(user.getEmail())) {
            mailService.sendQuietly(user.getEmail(), "refund_completed", Map.of(
                "nickname", nicknameOf(user),
                "benefitTitle", membership ? "会员订单退款已完成" : "Agent 额度订单退款已完成",
                "benefitDetail", detail));
        }
        if (hasText(user.getPhone())) {
            smsService.sendNoticeQuietly(user.getPhone(), "refund_completed",
                Map.of("orderNo", order.getOrderNo(), "amount", amount), order.getUserId());
        }
    }

    /** 赠送撤销只发邮件不发短信：赠送没收钱，再让用户付短信费说不过去 */
    private void notifyGiftRevoked(VhOrder order, boolean membership) {
        VhUser user = userService.getById(order.getUserId());
        if (user == null || !hasText(user.getEmail())) {
            return;
        }
        mailService.sendQuietly(user.getEmail(), "benefit_revoked", Map.of(
            "nickname", nicknameOf(user),
            "benefitTitle", membership ? "平台赠送的会员已撤销" : "平台赠送的额度已撤销",
            "benefitDetail", membership
                ? "赠送的会员权益已回收，如有疑问请联系客服。"
                : "赠送的 " + order.getCredits() + " Credits 已回收。"));
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String nicknameOf(VhUser user) {
        return hasText(user.getNickname()) ? user.getNickname() : "同学";
    }

    /* ===== 组装 ===== */

    private List<AdminOrderVO> assemble(List<VhOrder> orders) {
        if (orders.isEmpty()) {
            return List.of();
        }
        // 一次把买家、操作员、撤销人都查出来：后台详情要显示「谁办的」，不能只给 ID
        List<Long> relatedUserIds = orders.stream()
            .flatMap(order -> Stream.of(order.getUserId(), order.getOperatorId(),
                order.getRevokeOperator()))
            .filter(Objects::nonNull)
            .distinct()
            .toList();
        Map<Long, VhUser> users = userService.listByIds(relatedUserIds).stream()
            .collect(Collectors.toMap(VhUser::getId, Function.identity(), (a, b) -> a));
        List<Long> planIds = orders.stream().map(VhOrder::getPlanId)
            .filter(java.util.Objects::nonNull).distinct().toList();
        Map<Long, VhPlan> plans = planIds.isEmpty() ? Collections.emptyMap()
            : planMapper.selectList(Wrappers.<VhPlan>lambdaQuery().in(VhPlan::getId, planIds)).stream()
                .collect(Collectors.toMap(VhPlan::getId, Function.identity(), (a, b) -> a));
        Map<String, VhOrderRefund> refunds = refundsOf(orders.stream().map(VhOrder::getOrderNo).toList());

        return orders.stream().map(order -> {
            VhUser user = users.get(order.getUserId());
            VhPlan plan = order.getPlanId() == null ? null : plans.get(order.getPlanId());
            VhUser operator = order.getOperatorId() == null ? null : users.get(order.getOperatorId());
            VhUser revoker = order.getRevokeOperator() == null ? null
                : users.get(order.getRevokeOperator());
            // 额度订单带上买家当前余额：退款会把已消耗的部分变成负余额，运营下手前能看见
            Integer buyerCredits = KIND_CREDIT.equals(order.getKind())
                ? agentCreditService.balance(order.getUserId()) : null;
            return new AdminOrderVO(order.getId(), order.getOrderNo(), order.getUserId(),
                user == null ? "已注销" : user.getNickname(), order.getKind(), order.getPlanId(),
                plan == null ? null : plan.getName(), order.getAmountYuan(), order.getCredits(),
                buyerCredits, order.getStatus(), order.getChannel(),
                order.getTradeNo(), order.getPayAnomaly(), order.getPaidAt(),
                order.getRefundAmount(), order.getRefundReason(), order.getRefundAt(),
                order.getRefundOperator(), order.getCreateTime(),
                RefundVO.of(refunds.get(order.getOrderNo())),
                order.getOperatorId(), operator == null ? null : operator.getNickname(),
                order.getRemark(), order.getRevokeReason(), order.getRevokeOperator(),
                revoker == null ? null : revoker.getNickname(), order.getRevokeAt());
        }).toList();
    }

    /** 一笔订单可能有多张退款单（失败后重试），优先取最后一张 */
    private Map<String, VhOrderRefund> refundsOf(List<String> orderNos) {
        if (orderNos.isEmpty()) {
            return Collections.emptyMap();
        }
        List<VhOrderRefund> rows = refundMapper.selectList(Wrappers.<VhOrderRefund>lambdaQuery()
            .in(VhOrderRefund::getOrderNo, orderNos)
            .orderByDesc(VhOrderRefund::getId));
        return rows.stream().collect(Collectors.toMap(VhOrderRefund::getOrderNo, Function.identity(),
            (first, second) -> first));
    }

    private List<Long> matchingUserIds(String keyword) {
        return userService.list(Wrappers.<VhUser>lambdaQuery()
                .select(VhUser::getId)
                .and(wrapper -> wrapper.like(VhUser::getNickname, keyword)
                    .or().like(VhUser::getUsername, keyword))
                .last("LIMIT 200"))
            .stream().map(VhUser::getId).toList();
    }

    private VhOrder newOrder(Long userId, String kind, String channel, Long operatorId, Date now) {
        VhOrder order = new VhOrder();
        order.setOrderNo(newOrderNo());
        order.setUserId(userId);
        order.setKind(kind);
        order.setStatus(PENDING);
        order.setChannel(channel);
        order.setOperatorId(operatorId);
        order.setCreateTime(now);
        order.setUpdateTime(now);
        return order;
    }

    private VhUser requireUser(Long userId) {
        VhUser user = userService.getById(userId);
        if (user == null) {
            throw BizException.notFound("账号不存在");
        }
        return user;
    }

    private VhPlan requirePlan(Long planId) {
        VhPlan plan = planId == null ? null : planMapper.selectById(planId);
        if (plan == null || !Integer.valueOf(1).equals(plan.getStatus())) {
            throw BizException.notFound("套餐不存在或已下架");
        }
        return plan;
    }

    private static String trim(String value, int max) {
        if (value == null) {
            return null;
        }
        String text = value.trim();
        if (text.isEmpty()) {
            return null;
        }
        return text.length() > max ? text.substring(0, max) : text;
    }

    /** 订单号：日期 + 随机，与在线订单同一套规则，不带用户信息 */
    private String newOrderNo() {
        String time = new SimpleDateFormat("yyyyMMddHHmmss").format(new Date());
        return "LV" + time + (random.nextInt(90000) + 10000);
    }

    private String newRefundNo() {
        String time = new SimpleDateFormat("yyyyMMddHHmmss").format(new Date());
        return "RF" + time + (random.nextInt(90000) + 10000);
    }
}
