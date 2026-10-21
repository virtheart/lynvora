package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;

/** 简历版本：不可变快照。回退也只新增，不删旧版本。 */
@TableName(value = "vh_resume_version")
@Data
public class VhResumeVersion implements Serializable {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long resumeId;

    private Integer versionNo;

    private String dataJson;

    private String presentationJson;

    private Long templateId;

    private String templateSnapshot;

    /** create / manual / ai / template / rollback / import */
    private String changeType;

    private String changeSummary;

    private Integer sourceVersionNo;

    private Long sourceConversationId;

    private Date createTime;

    private Integer deleted;
}
