package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;

/**
 * 短信黑名单。风控自动拉黑与管理员手动拉黑共用一张表；
 * 解封到期自动失效，管理员也可随时手动移除。
 */
@Data
@TableName("vh_sms_blacklist")
public class VhSmsBlacklist implements Serializable {

    /** ID */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 黑名单类型：phone / ip */
    private String targetType;

    /** 手机号或 IP */
    private String target;

    /** 拉黑原因 */
    private String reason;

    /** 来源：auto 风控自动 / admin 管理员手动 */
    private String createdBy;

    /** 解封时间；到期自动失效 */
    private Date expireAt;

    /** 拉黑时间 */
    private Date createTime;

    private static final long serialVersionUID = 1L;
}
