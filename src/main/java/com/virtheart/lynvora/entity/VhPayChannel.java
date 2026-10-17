package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.util.Date;
import lombok.Data;

/**
 * 支付渠道参数表
 *
 * <p>一个渠道（alipay / wechat）若干行参数，{@code cfgKey} 在渠道内唯一。
 * 密钥类参数的 {@code valueType=secret}：后台只显示掩码，接口不下发。
 */
@TableName(value = "vh_pay_channel")
@Data
public class VhPayChannel {

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    @TableField("channel")
    private String channel;

    @TableField("cfg_key")
    private String cfgKey;

    @TableField("cfg_value")
    private String cfgValue;

    @TableField("label")
    private String label;

    @TableField("description")
    private String description;

    @TableField("value_type")
    private String valueType;

    @TableField("sort")
    private Integer sort;

    @TableField("create_time")
    private Date createTime;

    @TableField("update_time")
    private Date updateTime;

    @TableField("deleted")
    private Integer deleted;
}
