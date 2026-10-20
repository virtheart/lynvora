package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.stp.StpUtil;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.vo.AdminOrderVO;
import com.virtheart.lynvora.entity.vo.RefundVO;
import com.virtheart.lynvora.service.OrderAdminService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 后台订单运营：列表、详情、退款。
 *
 * <p>整类要求管理员——这里能看全站流水、能动用户已付的钱，权限错放等于把收银台交出去。
 * 不提供手工关单：未支付订单满 24 小时由系统自动关闭；已支付订单只能走退款。
 * 发起退款会真实调用支付宝/微信原路退款；微信异步，用 sync 推进状态。
 */
@RestController
@RequestMapping("/admin/order")
@RequiredArgsConstructor
@SaCheckRole(BuiltInRole.ADMIN_CODE)
public class OrderAdminController {

    private final OrderAdminService orderAdminService;

    /** 订单分页：status / kind 精确过滤，keyword 匹配订单号或用户昵称/登录名 */
    @GetMapping
    public Result<PageResult<AdminOrderVO>> page(@RequestParam(defaultValue = "1") long pageNum,
                                                 @RequestParam(defaultValue = "20") long pageSize,
                                                 @RequestParam(required = false) String status,
                                                 @RequestParam(required = false) String kind,
                                                 @RequestParam(required = false) String keyword) {
        return Result.ok(orderAdminService.page(status, kind, keyword, pageNum, pageSize));
    }

    @GetMapping("/{orderNo}")
    public Result<AdminOrderVO> detail(@PathVariable String orderNo) {
        return Result.ok(orderAdminService.detail(orderNo));
    }

    /** 发起退款：调用渠道原路退款，成功即回收权益并冲正佣金 */
    @PostMapping("/{orderNo}/refund")
    public Result<RefundVO> refund(@PathVariable String orderNo, @RequestBody RefundRequest dto) {
        return Result.ok(orderAdminService.requestRefund(orderNo, dto.reason(),
            StpUtil.getLoginIdAsLong()));
    }

    /** 同步渠道退款状态：微信异步退款、或发起后网络中断时的兜底 */
    @PostMapping("/{orderNo}/refund/sync")
    public Result<RefundVO> syncRefund(@PathVariable String orderNo) {
        return Result.ok(orderAdminService.syncRefund(orderNo, StpUtil.getLoginIdAsLong()));
    }

    /** 手工确认已退款：渠道接口查不到但后台已到账时使用 */
    @PostMapping("/{orderNo}/refund/confirm")
    public Result<RefundVO> confirmRefund(@PathVariable String orderNo,
                                          @RequestBody(required = false) RefundConfirm dto) {
        String channelRefundNo = dto == null ? null : dto.channelRefundNo();
        return Result.ok(orderAdminService.confirmRefund(orderNo, StpUtil.getLoginIdAsLong(),
            channelRefundNo));
    }

    /** 撤销退款申请：订单回到 paid */
    @PostMapping("/{orderNo}/refund/cancel")
    public Result<RefundVO> cancelRefund(@PathVariable String orderNo) {
        return Result.ok(orderAdminService.cancelRefund(orderNo, StpUtil.getLoginIdAsLong()));
    }

    public record RefundRequest(String reason) {

    }

    public record RefundConfirm(String channelRefundNo) {

    }
}
