package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;

/**
 * 简历模板。配置驱动，不存用户内容；已有简历渲染读的是自己的快照。
 *
 * <p>{@code configJson} 是线上版本，编辑中的内容在 {@code draftConfigJson}，
 * 发布时覆盖并升版本——保存草稿不影响线上。
 */
@TableName(value = "vh_resume_template")
@Data
public class VhResumeTemplate implements Serializable {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private String code;

    private String name;

    private String categoryCode;

    private String description;

    private Long coverFileId;

    private String configJson;

    private String draftConfigJson;

    private String tier;

    /** 0 草稿 1 已发布 2 已下架 */
    private Integer status;

    private Integer recommended;

    private Integer sort;

    private Integer version;

    private Date createTime;

    private Date updateTime;

    private Integer deleted;
}
