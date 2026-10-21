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

    /** 会员订单：下单时选择的到期提醒，发货时写进 vh_membership */
    @TableField("renew_remind")
    private Integer renewRemind;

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

    /** 操作员：线下收款登记、平台赠送的发起人；在线支付订单为空 */
    @TableField("operator_id")
    private Long operatorId;

    /** 内部备注：线下收款说明或赠送原因，不对用户展示 */
    @TableField("remark")
    private String remark;

    /** 赠送请求幂等号：同一份表单重复提交只落一单 */
    @TableField("request_id")
    private String requestId;

    @TableField("revoke_reason")
    private String revokeReason;

    /** 撤销赠送的管理员 */
    @TableField("revoke_operator")
    private Long revokeOperator;

    @TableField("revoke_at")
    private Date revokeAt;

    @TableField("create_time")
    private Date createTime;

    @TableField("update_time")
    private Date updateTime;

    @TableField("deleted")
    private Integer deleted;
}
