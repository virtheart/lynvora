package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;

/**
 * 短信发送记录。风控审计与后台查询的依据：每封短信无论成败都留一行。
 */
@Data
@TableName("vh_sms_log")
public class VhSmsLog implements Serializable {

    /** ID */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 接收手机号 */
    private String phone;

    /** 场景：login / bind / unbind / password_reset / membership_expire */
    private String scene;

    /** 模板CODE */
    private String templateCode;

    /** 发起请求的 IP */
    private String ip;

    /** 关联用户（登录后场景才有） */
    private Long userId;

    /** 发送结果：1成功 0失败 */
    private Integer success;

    /** 失败原因 */
    private String errorMsg;

    /** 发送时间 */
    private Date createTime;

    private static final long serialVersionUID = 1L;
}
