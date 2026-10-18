package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.io.Serializable;
import java.util.Date;
import lombok.Data;
import lombok.ToString;

/**
 * 用户表
 *
 * <p>密码散列与微信 unionid 打上 {@code @JsonIgnore} + {@code @ToString.Exclude}：
 * 正常链路只出 VO，这两个字段本来就不会到前端；这道兜底是为了防止以后有人
 * 图省事直接返回实体，或者把对象丢进日志——那是能拿去离线爆破/定位真人的原料。
 */
@TableName(value ="vh_user")
@Data
public class VhUser implements Serializable {
    /**
     * ID
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 账号
     */
    private String username;

    /**
     * 密码（BCrypt 散列，绝不外发、不进日志）
     */
    @JsonIgnore
    @ToString.Exclude
    private String password;

    /**
     * 昵称
     */
    private String nickname;

    /**
     * 头像
     */
    private String avatar;

    /**
     * 邮箱
     */
    private String email;

    /**
     * 手机号
     */
    private String phone;

    /**
     * 微信 unionid：只在服务端用于认人，出参一律用布尔 {@code wechatBound} 代替
     */
    @JsonIgnore
    @ToString.Exclude
    private String wxUnionid;

    /**
     * 支付宝用户 ID：同 unionid 一样只用于认人，出参用布尔 {@code alipayBound} 代替
     */
    @JsonIgnore
    @ToString.Exclude
    private String alipayUserId;

    /**
     * 状态
     */
    private Integer status;

    /**
     * 最近登录时间
     */
    private Date lastLoginTime;

    /**
     * 创建时间
     */
    private Date createTime;

    /**
     * 更新时间
     */
    private Date updateTime;

    /**
     * 逻辑删除：0正常 1已删除
     */
    private Integer deleted;

    /**
     * 注销冷冻期截止时间：非 NULL 表示已申请注销，到期由定时任务物理删除；撤销注销置回 NULL
     */
    private Date deleteAt;

    @TableField(exist = false)
    private static final long serialVersionUID = 1L;

}