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
import com.virtheart.lynvora.entity.vo.AdminOrderVO;
import com.virtheart.lynvora.entity.vo.RefundVO;
import com.virtheart.lynvora.mapper.VhOrderMapper;
import com.virtheart.lynvora.mapper.VhOrderRefundMapper;
import com.virtheart.lynvora.mapper.VhPlanMapper;
import com.virtheart.lynvora.service.AgentCreditService;
import com.virtheart.lynvora.service.AlipayService;
import com.virtheart.lynvora.service.AlipayService.AlipayRefund;
import com.virtheart.lynvora.service.MembershipService;
import com.virtheart.lynvora.service.OrderAdminService;
import com.virtheart.lynvora.service.PartnerService;
import com.virtheart.lynvora.service.VhPayChannelService;
import com.virtheart.lynvora.service.VhUserService;
import com.virtheart.lynvora.service.WechatPayService;
import com.virtheart.lynvora.service.WechatPayService.WechatRefund;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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

    private static final String KIND_MEMBERSHIP = "membership";
    private static final String KIND_CREDIT = "credit";

    private static final String CHANNEL_WECHAT = "wechat";

    private final SecureRandom random = new SecureRandom();

    private final VhOrderMapper orderMapper;
    private final VhOrderRefundMapper refundMapper;
    private final VhPlanMapper planMapper;
    private final VhUserService userService;
    private final MembershipService membershipService;
    private final AgentCreditService agentCreditService;
    private final PartnerService partnerService;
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
    public RefundVO requestRefund(String orderNo, String reason, Long operatorId) {
        VhOrder order = orderMapper.selectOne(Wrappers.<VhOrder>lambdaQuery()
            .eq(VhOrder::getOrderNo, orderNo), false);
        if (order == null) {
            throw BizException.notFound("订单不存在");
        }
        if (!PAID.equals(order.getStatus())) {
            throw new BizException(409, "只有已支付订单可以退款");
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

        if (!payChannelService.enabled(order.getChannel())) {
            // 渠道没配好时不要改订单状态：直接告诉运营缺什么
            return failFast(orderNo, "支付渠道未启用或参数不完整，请先到「支付配置」补齐");
        }

        VhOrderRefund refund = new VhOrderRefund();
        refund.setRefundNo(newRefundNo());
        refund.setOrderNo(orderNo);
        refund.setUserId(order.getUserId());
        refund.setAmount(order.getAmountYuan());
        refund.setReason(trimmed);
        refund.setStatus(VhOrderRefund.STATUS_PROCESSING);
        refund.setRequestOperatorId(operatorId);
        refund.setAttempts(1);
        refund.setChannelTime(new Date());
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

    @Override
    @Transactional
    public RefundVO syncRefund(String orderNo, Long operatorId) {
        VhOrder order = orderMapper.selectOne(Wrappers.<VhOrder>lambdaQuery()
            .eq(VhOrder::getOrderNo, orderNo), false);
        if (order == null) {
            throw BizException.notFound("订单不存在");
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
        return finalizeRefund(order, refund, operatorId, "MANUAL", refund.getChannelRefundId());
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
        } else {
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

        revokeBenefits(order);
        partnerService.reverseCommission(order.getOrderNo(), "订单退款 " + order.getOrderNo());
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

    private void revokeBenefits(VhOrder order) {
        if (KIND_MEMBERSHIP.equals(order.getKind())) {
            revokeMembership(order);
            return;
        }
        if (KIND_CREDIT.equals(order.getKind()) && order.getCredits() != null) {
            agentCreditService.refund(order.getUserId(), order.getCredits(), order.getOrderNo());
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

    /* ===== 组装 ===== */

    private List<AdminOrderVO> assemble(List<VhOrder> orders) {
        if (orders.isEmpty()) {
            return List.of();
        }
        List<Long> userIds = orders.stream().map(VhOrder::getUserId).distinct().toList();
        Map<Long, VhUser> users = userService.listByIds(userIds).stream()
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
            // 额度订单带上买家当前余额：退款会把已消耗的部分变成负余额，运营下手前能看见
            Integer buyerCredits = KIND_CREDIT.equals(order.getKind())
                ? agentCreditService.balance(order.getUserId()) : null;
            return new AdminOrderVO(order.getId(), order.getOrderNo(), order.getUserId(),
                user == null ? "已注销" : user.getNickname(), order.getKind(), order.getPlanId(),
                plan == null ? null : plan.getName(), order.getAmountYuan(), order.getCredits(),
                buyerCredits, order.getAutoRenew(), order.getStatus(), order.getChannel(),
                order.getTradeNo(), order.getPayAnomaly(), order.getPaidAt(),
                order.getRefundAmount(), order.getRefundReason(), order.getRefundAt(),
                order.getRefundOperator(), order.getCreateTime(),
                RefundVO.of(refunds.get(order.getOrderNo())));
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

    private String newRefundNo() {
        String time = new SimpleDateFormat("yyyyMMddHHmmss").format(new Date());
        return "RF" + time + (random.nextInt(90000) + 10000);
    }
}
