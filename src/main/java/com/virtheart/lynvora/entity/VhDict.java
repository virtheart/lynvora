package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;

/**
 * 通用字典表：父子结构，一张表装多类可选值。
 *
 * <p>为什么不用代码常量：行业、专业技能这类值会增长，改它们不该发版；而学历档位、企业性质
 * 这种与判断逻辑绑死的小枚举仍留在代码里（见前端 types/console.ts）。
 */
@TableName(value = "vh_dict")
@Data
public class VhDict implements Serializable {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 字典类型：industry 行业 */
    private String type;

    /** 父节点ID，0 表示顶级 */
    private Long parentId;

    /** 同一类型内唯一的编码：行业门类 A-T、大类两位数字 */
    private String code;

    private String name;

    /** 层级，从 1 开始 */
    private Integer level;

    /** 同级排序，小的在前 */
    private Integer sort;

    /** 状态：1启用 0停用 */
    private Integer status;

    private Date createTime;

    private Date updateTime;

    private Integer deleted;
}
