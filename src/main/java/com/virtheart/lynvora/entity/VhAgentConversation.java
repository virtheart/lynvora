package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;

/**
 * Agent 会话：一个用户多轮对话的容器。
 */
@Data
@TableName("vh_agent_conversation")
public class VhAgentConversation implements Serializable {

    /** ID */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 所属用户 */
    private Long userId;

    /** 会话标题，默认取首条消息截断 */
    private String title;

    /** 会话指定的模型；NULL = 用系统默认（priority 最高） */
    private Long modelId;

    /** 最后一条消息时间，会话列表排序用 */
    private Date lastMessageAt;

    /** 逻辑删除 */
    @TableLogic
    private Integer deleted;

    /** 创建时间 */
    private Date createTime;

    /** 更新时间 */
    private Date updateTime;

    private static final long serialVersionUID = 1L;
}
