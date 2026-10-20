package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.util.Date;
import lombok.Data;

/**
 * 支付订单表
 *
 * <p>先下单、后支付：权益只在渠道回调验签通过后发放，客户端说「我付了」不算数。
 */
@TableName(value = "vh_order")
@Data
public class VhOrder {

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    @TableField("order_no")
    private String orderNo;

    @TableField("user_id")
    private Long userId;

    @TableField("kind")
    private String kind;

    @TableField("plan_id")
    private Long planId;

    @TableField("amount_yuan")
    private BigDecimal amountYuan;

    @TableField("credits")
    private Integer credits;

    /** 会员订单：用户选的「到期自动续订」，发货时写进 vh_membership */
    @TableField("auto_renew")
    private Integer autoRenew;

    @TableField("status")
    private String status;

    @TableField("channel")
    private String channel;

    @TableField("trade_no")
    private String tradeNo;

    @TableField("paid_at")
    private Date paidAt;

    /** 退款金额：仅退款单有值，订单原始金额不动 */
    @TableField("refund_amount")
    private BigDecimal refundAmount;

    @TableField("refund_reason")
    private String refundReason;

    @TableField("refund_at")
    private Date refundAt;

    /** 确认退款的后台账号 ID */
    @TableField("refund_operator")
    private Long refundOperator;

    /** 关单时间：超时未支付由系统写入，用于审计与排查「关单后的支付回调」 */
    @TableField("close_at")
    private Date closeAt;

    /** 支付异常：金额不符等；有值时不会自动关单，留给人工核对 */
    @TableField("pay_anomaly")
    private String payAnomaly;

    @TableField("create_time")
    private Date createTime;

    @TableField("update_time")
    private Date updateTime;

    @TableField("deleted")
    private Integer deleted;
}
