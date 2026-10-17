package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;

/**
 * 岗位表
 */
@TableName(value ="vh_position")
@Data
public class VhPosition implements Serializable {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 所属公司ID
     */
    private Long companyId;

    /**
     * 工作城市编码，指向 vh_region.adcode；NULL = 公告未注明
     */
    private String cityCode;

    /**
     * 职位名称
     */
    private String title;

    /**
     * 招聘批次年份，"2027 届"记 2027；社会招聘为 NULL
     */
    private Integer batchYear;

    /**
     * 招聘季：秋招/春招/社会招聘
     */
    private String batchSeason;

    /**
     * 学历要求下限：不限/大专/本科/硕士/博士；NULL=公告未注明
     */
    private String educationFloor;

    /**
     * 年龄限制，照公告原文
     */
    private String ageRequirement;

    /**
     * 工作经验
     */
    private String experienceRequirement;

    /**
     * 岗位要求，公告原文
     */
    private String requirements;

    /**
     * 投递截止时间；NULL=公告未注明
     */
    private Date deadline;

    /**
     * 公告原文地址，会员权益字段
     */
    private String sourceUrl;

    /**
     * 网申入口地址，会员权益字段
     */
    private String applyUrl;

    /**
     * 状态：1上架 0下架
     */
    private Integer status;

    /**
     * 创建时间，即收录日期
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
