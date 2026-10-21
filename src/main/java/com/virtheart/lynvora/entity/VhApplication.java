package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;

/**
 * 一条投递。
 *
 * <p>公司、职位、城市、链接都是**下单时的快照**：岗位被下架或删除后，个人进展不能跟着消失。
 * 代价是岗位改了这些字段这里不会同步——对一份"我投过什么"的记录来说，快照才是对的。
 */
@TableName(value = "vh_application")
@Data
public class VhApplication implements Serializable {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long userId;

    /** 来源岗位，可为空：岗位删除后这里留着历史 id */
    private Long positionId;

    private String company;

    private String role;

    private String category;

    private String city;

    private String announcementUrl;

    private String applyUrl;

    /** 投递所用的简历；简历删除后链接失效，但标题快照仍保留 */
    private Long resumeId;

    private Long resumeVersionId;

    private String resumeTitle;

    private Date createTime;

    private Date updateTime;

    private Integer deleted;
}
