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

    @TableField("create_time")
    private Date createTime;

    @TableField("update_time")
    private Date updateTime;

    @TableField("deleted")
    private Integer deleted;
}
