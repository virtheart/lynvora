package com.virtheart.lynvora.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.util.Date;
import lombok.Data;

/**
 * 站内通知表
 *
 * <p>{@code bizKey} 是业务去重键：同一事件（同一条截止提醒、同一笔订阅）只发一次，
 * 由 (user_id, biz_key) 唯一索引保证——定时任务重跑、接口重放都不会变成第二次打扰。
 */
@TableName(value = "vh_notification")
@Data
public class VhNotification {

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    @TableField("user_id")
    private Long userId;

    @TableField("type")
    private String type;

    @TableField("title")
    private String title;

    @TableField("content")
    private String content;

    @TableField("href")
    private String href;

    @TableField("biz_key")
    private String bizKey;

    /**
     * 是否已读。列名是 {@code is_read} 而不是 {@code read}：read 是 MySQL 保留字，
     * 裸拼进 SQL 会直接语法错误，而 MP 不会替我们加反引号。
     */
    @TableField("is_read")
    private Integer isRead;

    @TableField("create_time")
    private Date createTime;

    @TableField("update_time")
    private Date updateTime;

    @TableField("deleted")
    private Integer deleted;
}
