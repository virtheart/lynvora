package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.stp.StpUtil;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.GiftGrantDTO;
import com.virtheart.lynvora.entity.dto.ManualGrantDTO;
import com.virtheart.lynvora.entity.vo.AdminOrderVO;
import com.virtheart.lynvora.entity.vo.RefundVO;
import com.virtheart.lynvora.service.OrderAdminService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 后台订单运营：列表、详情、线下收款登记、平台赠送、退款与撤销。
 *
 * <p>整类要求管理员——这里能看全站流水、能动用户已付的钱，权限错放等于把收银台交出去。
 * 不提供手工关单：未支付订单满 24 小时由系统自动关闭。
 * 在线退款会真实调用支付宝/微信；线下收款不调渠道，退回后再确认；赠送只能撤销，不能退款。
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

    /** 登记线下收款（现金、数字人民币、对公转账等）：立即发货，凭证号全局唯一 */
    @PostMapping("/manual")
    public Result<AdminOrderVO> grantManual(@Valid @RequestBody ManualGrantDTO dto) {
        return Result.ok(orderAdminService.grantManual(dto, StpUtil.getLoginIdAsLong()));
    }

    /** 平台赠送：0 元订单，不产生营收与佣金；requestId 保证重复提交只发一次 */
    @PostMapping("/gift")
    public Result<AdminOrderVO> grantGift(@Valid @RequestBody GiftGrantDTO dto) {
        return Result.ok(orderAdminService.grantGift(dto, StpUtil.getLoginIdAsLong()));
    }

    /** 撤销赠送：回收权益，订单置为 revoked */
    @PostMapping("/{orderNo}/gift/revoke")
    public Result<AdminOrderVO> revokeGift(@PathVariable String orderNo,
                                           @RequestBody RevokeRequest dto) {
        return Result.ok(orderAdminService.revokeGift(orderNo, dto.reason(),
            StpUtil.getLoginIdAsLong()));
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

    public record RevokeRequest(String reason) {

    }
}
