package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;

/**
 * 公司表
 */
@TableName(value ="vh_company")
@Data
public class VhCompany implements Serializable {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 展示用简称
     */
    private String name;

    /**
     * 工商全称
     */
    private String fullName;

    /**
     * 所属行业编码，指向 vh_dict(code, type=industry)
     */
    private String industryCode;

    /**
     * 企业性质：国企/央企/外资/合资/民营/事业单位/其他
     */
    private String ownership;

    /**
     * 机构简介
     */
    private String about;

    /**
     * 状态：1启用 0停用
     */
    private Integer status;

    /**
     * 创建时间
     */
    private Date createTime;

    /**
     * 更新时间
     */
    private Date updateTime;

    /**
     * 逻辑删除：0正常 1已删除
     */
    private Integer deleted;

    @TableField(exist = false)
    private static final long serialVersionUID = 1L;
}
