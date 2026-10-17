package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;
import lombok.ToString;

/**
 * 系统配置：键值 + 展示元数据。
 *
 * <p>后台表单是按这张表的数据生成的，新增一个配置项只要插一行，前端不用改。
 *
 * <p>{@code cfgValue} 打上 {@code @JsonIgnore} + {@code @ToString.Exclude}：
 * 里面会放 SMTP 密码这类凭据，正常链路只出 VO（secret 类型连掩码都不出），
 * 这道兜底防的是以后有人图省事直接返回实体，或把对象丢进日志。
 */
@TableName(value = "vh_config")
@Data
public class VhConfig implements Serializable {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 配置键，全局唯一，形如 mail.smtp_host */
    private String cfgKey;

    /** 配置值；secret 类型出参一律掩码 */
    @JsonIgnore
    @ToString.Exclude
    private String cfgValue;

    /** 分组：mail / site / payment，后台按它分卡片 */
    private String cfgGroup;

    private String label;

    private String description;

    /** string / number / boolean / secret */
    private String valueType;

    private Integer sort;

    private Date createTime;

    private Date updateTime;

    private Integer deleted;
}
