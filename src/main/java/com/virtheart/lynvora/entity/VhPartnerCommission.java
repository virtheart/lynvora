package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.math.BigDecimal;
import java.util.Date;
import lombok.Data;

/**
 * 推广佣金流水：金额与费率都是下单那一刻的快照。
 *
 * <p>{@code order_no} 唯一——支付回调重放、主动查询补发货都不会重复计佣。
 * 退款时置 {@code reversed}，不删行：后台要能看出「曾经赚过又冲掉」。
 */
@TableName("vh_partner_commission")
@Data
public class VhPartnerCommission implements Serializable {

    public static final String STATUS_PENDING = "pending";
    public static final String STATUS_SETTLED = "settled";
    public static final String STATUS_REVERSED = "reversed";

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 伙伴（邀请人）的用户 ID */
    private Long partnerId;

    private String orderNo;

    private Long buyerId;

    /** membership / credit */
    private String orderKind;

    private BigDecimal orderAmount;

    /** 0.2000 = 20% */
    private BigDecimal rate;

    private BigDecimal amount;

    /** pending / settled / reversed */
    private String status;

    private Date settleTime;

    private String reverseNote;

    private Date createTime;

    private Date updateTime;
}
