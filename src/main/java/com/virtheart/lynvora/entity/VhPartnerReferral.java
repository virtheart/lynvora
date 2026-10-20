package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;

/**
 * 推广归因：被邀请人终身只归一个邀请人（invitee_id 唯一索引）。
 *
 * <p>单独一张表而不是往 vh_user 加 inviter_id：归因是伙伴域的事实，
 * 账号被停用、被注销都不该影响已经产生的归因记录。
 */
@TableName("vh_partner_referral")
@Data
public class VhPartnerReferral implements Serializable {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 邀请人的用户 ID */
    private Long inviterId;

    /** 被邀请人的用户 ID，唯一 */
    private Long inviteeId;

    /** 注册时使用的邀请码快照 */
    private String inviteCode;

    /** 来源：web / app / miniprogram */
    private String source;

    private Date createTime;
}
