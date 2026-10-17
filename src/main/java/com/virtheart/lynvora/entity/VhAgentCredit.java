package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.math.BigDecimal;
import java.util.Date;
import lombok.Data;

/**
 * Agent 额度流水表：只记变动，不存余额。
 *
 * <p>余额 = {@code SUM(change_credits)}。存一份冗余余额列就要在每次变动时锁行更新，
 * 还会和流水对不上；这张表的数据量是"每用户几十行"，求和足够便宜。
 *
 * <p>{@code welcome} 行由库里的生成列 {@code welcome_key} 唯一索引兜底，同一用户只可能有一条，
 * 并发首次访问也不会重复赠送。
 */
@TableName(value = "vh_agent_credit")
@Data
public class VhAgentCredit implements Serializable {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long userId;

    /** 本次变动：正数获得，负数消耗 */
    private Integer changeCredits;

    /** 类型：welcome 新人赠送 / purchase 购买 / consume 消耗 */
    private String kind;

    /** 购买金额（元），仅 purchase 有值 */
    private BigDecimal amountYuan;

    private String remark;

    private Date createTime;

    private Date updateTime;

    private Integer deleted;
}
