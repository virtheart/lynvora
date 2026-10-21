package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;

/**
 * 一份简历的当前草稿。{@code dataJson} 可能领先于最新版本；
 * 版本是 {@code vh_resume_version} 里的不可变快照。
 */
@TableName(value = "vh_resume")
@Data
public class VhResume implements Serializable {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long userId;

    private String title;

    private Long templateId;

    private String templateSnapshot;

    private String dataJson;

    private String presentationJson;

    private Long targetPositionId;

    private String targetPositionLabel;

    private Integer revision;

    private Integer lastVersionNo;

    private Integer draftDirty;

    private Date createTime;

    private Date updateTime;

    private Integer deleted;
}
