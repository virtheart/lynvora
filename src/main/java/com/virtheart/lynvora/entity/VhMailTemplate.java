package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;

/**
 * 邮件模板：业务只传模板码与参数，主题和正文由运营在后台维护。
 *
 * <p>占位符写法 {@code {{key}}}，渲染在 MailServiceImpl 里，缺变量渲染成空串而不是报错——
 * 少一个名字不该让整封提醒发不出去。
 */
@TableName(value = "vh_mail_template")
@Data
public class VhMailTemplate implements Serializable {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 模板码，业务代码按它调用，建好后不建议改 */
    private String code;

    private String name;

    private String subject;

    /** HTML 正文 */
    private String body;

    /** 可用变量说明，逗号分隔，只用于后台提示 */
    private String variables;

    private Integer status;

    private Date createTime;

    private Date updateTime;

    private Integer deleted;
}
