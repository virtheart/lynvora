package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;

/**
 * 行政区划表：省-市两级，代码用国标。
 *
 * <p>与通用字典分开是因为它的规则不一样：编码是国标（全局唯一、外部可核对）、层级固定、
 * 数据来自官方发布而不是运营逐条录入，更新方式也不同（整批导入）。
 *
 * <p>直辖市没有真正的市级节点：它的省级行同时充当城市（前端按「没有下级的省」处理）。
 */
@TableName(value = "vh_region")
@Data
public class VhRegion implements Serializable {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 父级ID，0 表示省级 */
    private Long parentId;

    /** 行政区划代码（国标 6 位） */
    private String adcode;

    private String name;

    /** 简称，如「贵州」 */
    private String shortName;

    /** 层级：1 省级 2 市级 */
    private Integer level;

    private Integer sort;

    /** 状态：1启用 0停用 */
    private Integer status;

    private Date createTime;

    private Date updateTime;

    private Integer deleted;
}
