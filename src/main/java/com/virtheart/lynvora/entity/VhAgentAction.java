package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;

/**
 * AI 提出的待确认动作。
 *
 * <p>写操作一律先落这张表，不直接动业务表：用户点确认卡片后才由 AgentActionService 执行。
 * 这样模型说错日期、选错记录时，最多产生一条待确认记录，不会污染真实数据。
 */
@Data
@TableName("vh_agent_action")
public class VhAgentAction implements Serializable {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long userId;

    /** profile_update / application_event */
    private String kind;

    /** profile_update 的段；application_event 为空 */
    private String section;

    /** 拟执行内容（JSON） */
    private String payload;

    /** 给用户看的摘要 */
    private String summary;

    /** pending / applied / rejected */
    private String status;

    private Date createTime;

    private Date appliedTime;

    private static final long serialVersionUID = 1L;
}
