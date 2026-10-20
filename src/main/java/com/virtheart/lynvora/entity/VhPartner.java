package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;

/**
 * 推广伙伴（代理）身份表：一个用户一行，持有一个唯一邀请码。
 *
 * <p>行是懒创建的：用户第一次打开推广页、需要拿到自己的码时才建。
 * 没有伙伴行的人也可能被邀请（被邀请人不需要是伙伴），归因只依赖邀请人的行。
 */
@TableName("vh_partner")
@Data
public class VhPartner implements Serializable {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long userId;

    /** 6 位邀请码，字符表去掉 I/L/O/U */
    private String inviteCode;

    /** 1 正常 0 停用 */
    private Integer status;

    private Date createTime;

    private Date updateTime;
}
