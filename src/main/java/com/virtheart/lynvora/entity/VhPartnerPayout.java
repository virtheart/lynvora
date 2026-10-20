package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.math.BigDecimal;
import java.util.Date;
import lombok.Data;

/**
 * 推广佣金提现台账。
 *
 * <p>佣金流水只记「赚了多少」，这张表记「提了多少、打没打出去」。
 * 可提现余额 = 已结算佣金合计 - 本表 pending/paid 合计，不存冗余余额列。
 *
 * <p>{@code accountNo} 是打款账号，属于敏感信息：接口只对本人与管理员下发，后台列表脱敏。
 */
@TableName("vh_partner_payout")
@Data
public class VhPartnerPayout implements Serializable {

    public static final String STATUS_PENDING = "pending";
    public static final String STATUS_PAID = "paid";
    public static final String STATUS_REJECTED = "rejected";

    public static final String ACCOUNT_ALIPAY = "alipay";
    public static final String ACCOUNT_WECHAT = "wechat";
    public static final String ACCOUNT_BANK = "bank";

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private String payoutNo;

    /** 伙伴的用户 ID */
    private Long partnerId;

    private BigDecimal amount;

    /** alipay / wechat / bank */
    private String accountType;

    private String accountName;

    private String accountNo;

    /** pending / paid / rejected */
    private String status;

    private String rejectReason;

    private Long operatorId;

    private Date paidTime;

    private String requestNote;

    private Date createTime;

    private Date updateTime;
}
