package com.virtheart.lynvora.entity.dto;

import java.util.Date;
import lombok.Data;

/**
 * 岗位 + 招录主体的联表查询结果。
 *
 * <p>只给 mapper 用：字段名要和查询里的别名一一对上，出参一律经 vo 转换，
 * 不把这个"数据库形状"直接扔给前端。
 */
@Data
public class JobRow {

    private Long id;
    private Long companyId;
    private String cityCode;
    private String title;
    private Integer batchYear;
    private String batchSeason;
    private String educationFloor;
    private String ageRequirement;
    private String experienceRequirement;
    private String requirements;
    private Date deadline;
    private String sourceUrl;
    private String applyUrl;
    private Integer status;
    private Date createTime;
    private Date updateTime;

    /** 以下来自 vh_company */
    private String company;
    private String companyFullName;
    private String industryCode;
    private String ownership;
    private String companyAbout;
}
