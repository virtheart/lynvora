package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.math.BigDecimal;
import java.util.Date;
import lombok.Data;

/**
 * 会员套餐表。
 *
 * <p>一期只有一个年付全能套餐（29.9 元 / 年），但价格与有效期是<b>数据</b>不是常量：
 * 改价、上新品都走后台，不重发版本。
 */
@TableName(value = "vh_plan")
@Data
public class VhPlan implements Serializable {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 套餐编码，程序按它认套餐，不按中文名 */
    private String code;

    private String name;

    /** 价格（元） */
    private BigDecimal price;

    /** 有效期（月）：12 = 年付 */
    private Integer periodMonths;

    private String description;

    /** 权益清单，一行一条 */
    private String features;

    /** 状态：1上架 0下架 */
    private Integer status;

    private Date createTime;

    private Date updateTime;

    private Integer deleted;
}
