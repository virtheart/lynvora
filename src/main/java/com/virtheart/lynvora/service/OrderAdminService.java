package com.virtheart.lynvora.service;

import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.entity.dto.GiftGrantDTO;
import com.virtheart.lynvora.entity.dto.ManualGrantDTO;
import com.virtheart.lynvora.entity.vo.AdminOrderVO;
import com.virtheart.lynvora.entity.vo.RefundVO;

/**
 * 后台订单运营：查询、线下收款登记、平台赠送、退款与撤销。
 *
 * <p>不提供手工关单：未支付订单只有一条出口——下单满 24 小时由系统自动关闭。
 * 手工关单容易在「用户正在付款」时误伤，且关单本身不产生任何收益。
 *
 * <p>在线退款默认真实调用渠道（支付宝同步 / 微信异步）：渠道受理成功后立即回收权益、冲正佣金；
 * 微信返回 PROCESSING 时订单停在 refunding，由「同步状态」或定时任务推进。
 * 线下收款不经过渠道：发起后退款单停在处理中，运营线下退回款项后再点确认。
 *
 * <p>赠送不是收款：金额固定为 0、不产生佣金，撤销后订单状态是 revoked 而不是 refunded。
 */
public interface OrderAdminService {

    PageResult<AdminOrderVO> page(String status, String kind, String keyword, long pageNum, long pageSize);

    AdminOrderVO detail(String orderNo);

    /** 登记线下收款：创建 manual 订单并立即按 paid 发货；收款凭证号全局唯一 */
    AdminOrderVO grantManual(ManualGrantDTO dto, Long operatorId);

    /** 平台赠送：创建 0 元 gift 订单并立即发货；requestId 保证重复提交只发一次 */
    AdminOrderVO grantGift(GiftGrantDTO dto, Long operatorId);

    /** 撤销赠送：回收权益，订单置为 revoked；不涉及任何资金退回 */
    AdminOrderVO revokeGift(String orderNo, String reason, Long operatorId);

    /** 发起退款：调用渠道原路退款，成功即完成，处理中/失败都会留在退款单上 */
    RefundVO requestRefund(String orderNo, String reason, Long operatorId);

    /** 主动同步退款状态：微信异步退款、或发起后网络中断时的兜底 */
    RefundVO syncRefund(String orderNo, Long operatorId);

    /** 手工确认已退款：渠道后台确认到账但系统仍是 processing 时使用 */
    RefundVO confirmRefund(String orderNo, Long operatorId, String channelRefundNo);

    /** 撤销退款申请：仅在渠道未退款成功时可用，订单回到 paid */
    RefundVO cancelRefund(String orderNo, Long operatorId);
}
