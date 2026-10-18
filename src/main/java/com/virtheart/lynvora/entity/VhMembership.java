package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;

/**
 * 会员表：一个用户一条（{@code uk_vh_membership_user}）。
 *
 * <p>续费不新增行，直接在 {@code end_time} 上顺延——历史由订单/额度流水这类表承担，
 * 会员表本身只回答「现在是不是会员、到什么时候」。
 */
@TableName(value = "vh_membership")
@Data
public class VhMembership implements Serializable {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long userId;

    private Long planId;

    /** 本次生效起点 */
    private Date startTime;

    /** 到期时间，续费在此基础上顺延 */
    private Date endTime;

    /** 状态：1有效 0失效 */
    private Integer status;

    /** 0 本次开通 1 到期自动续订；到期由系统备好续费订单并通知，用户一键支付 */
    private Integer autoRenew;

    private Date createTime;

    private Date updateTime;

    private Integer deleted;
}
