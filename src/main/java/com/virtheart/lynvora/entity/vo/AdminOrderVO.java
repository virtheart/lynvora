package com.virtheart.lynvora.entity.vo;

import java.math.BigDecimal;
import java.util.Date;

/**
 * 后台订单行 / 详情共用一份形状：列表用不到的字段（tradeNo、退款单）由前端按需展示。
 *
 * @param nickname            下单人昵称，后台核对用
 * @param planName            会员订单的套餐名
 * @param buyerCreditBalance  买家当前额度余额（仅额度订单有值）：退款会让余额变负时，运营先看到
 * @param payAnomaly          支付异常说明（金额不符等）；有值的单不自动发货，需要人工核对
 * @param refund              退款单；未发起过退款为 null
 * @param operatorName        线下收款登记 / 赠送发起的管理员昵称
 * @param remark              内部备注：收款说明或赠送原因，只为后台核对，不对用户展示
 * @param revokeOperatorName  撤销赠送的管理员昵称
 */
public record AdminOrderVO(Long id, String orderNo, Long userId, String nickname, String kind,
                           Long planId, String planName, BigDecimal amount, Integer credits,
                           Integer buyerCreditBalance, String status,
                           String channel, String tradeNo, String payAnomaly, Date paidAt,
                           BigDecimal refundAmount, String refundReason, Date refundAt,
                           Long refundOperator, Date createTime, RefundVO refund,
                           Long operatorId, String operatorName, String remark,
                           String revokeReason, Long revokeOperator, String revokeOperatorName,
                           Date revokeAt) {

}
