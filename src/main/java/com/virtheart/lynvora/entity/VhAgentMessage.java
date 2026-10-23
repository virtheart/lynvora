package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.math.BigDecimal;
import java.util.Date;
import lombok.Data;

/**
 * Agent 消息。也是用量账单的事实源：每条 assistant 消息带模型快照、
 * tokens 计数与本条扣费——后台用量统计直接聚合这张表，不再单设调用日志表。
 */
@Data
@TableName("vh_agent_message")
public class VhAgentMessage implements Serializable {

    /** ID */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 所属会话 */
    private Long conversationId;

    /** 所属用户（冗余，便于按用户聚合） */
    private Long userId;

    /** 会话内序号，从 1 递增 */
    private Integer seq;

    /** 角色：user / assistant */
    private String role;

    /** 消息内容 */
    private String content;

    /** 思考链（reasoning_content），assistant 专用；只给「思考过程」面板看，不进正文 */
    private String reasoning;

    /** A2UI 卡片 surface（JSON）：历史回看时重新渲染岗位卡片 */
    private String uiPayload;

    /** 检索步骤（JSON 数组）：历史回看时还原「检索过程」 */
    private String stepsPayload;

    /** 引用来源（JSON 数组）：历史回看时还原来源面板 */
    private String sourcesPayload;

    /** 生成该消息的模型快照（assistant 专用） */
    private String modelCode;

    /** 输入 tokens */
    private Integer inputTokens;

    /** 输出 tokens */
    private Integer outputTokens;

    /** 耗时 ms */
    private Integer latencyMs;

    /** 本条消耗的 Credits（assistant 专用） */
    private Integer credits;

    /** 计价快照：扣费时用的售出价（Credits/百万tokens）。改价不改历史账 */
    private BigDecimal creditInput;

    /** 计价快照：扣费时用的售出价（Credits/百万tokens）。改价不改历史账 */
    private BigDecimal creditOutput;

    /** 计价快照：本条对应的供应商成本（元），按扣费时的成本价算 */
    private BigDecimal costYuan;

    /** 创建时间 */
    private Date createTime;

    private static final long serialVersionUID = 1L;
}
