package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.math.BigDecimal;
import java.util.Date;
import lombok.Data;

/**
 * 订单退款单：一次退款申请一行，保留发起人、确认人、原因与时间。
 *
 * <p>第一期退款是人工确认制：这里记录的是「系统内的申请」，真正的资金动作
 * 由运营在渠道商户后台完成。第二期接退款 API 后，channel_refund_no 存渠道退款单号。
 */
@TableName("vh_order_refund")
@Data
public class VhOrderRefund implements Serializable {

    public static final String STATUS_PROCESSING = "processing";
    public static final String STATUS_SUCCESS = "success";
    public static final String STATUS_FAILED = "failed";
    public static final String STATUS_CANCELLED = "cancelled";

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private String refundNo;

    private String orderNo;

    private Long userId;

    private BigDecimal amount;

    private String reason;

    /** processing / success / failed / cancelled */
    private String status;

    /** 渠道退款状态：SUCCESS / PROCESSING / CLOSED / ABNORMAL */
    private String channelStatus;

    /** 渠道退款单号：微信 refund_id */
    private String channelRefundId;

    /** 渠道返回的失败原因（不含签名报文） */
    private String errorMsg;

    /** 发起渠道退款次数 */
    private Integer attempts;

    /** 渠道状态最近一次同步时间 */
    private Date channelTime;

    private Long requestOperatorId;

    private Long confirmOperatorId;

    private String channelRefundNo;

    private Date finishTime;

    private Date createTime;

    private Date updateTime;
}
