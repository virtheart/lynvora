package com.virtheart.lynvora.service;

import com.github.yulichang.base.MPJBaseService;
import com.virtheart.lynvora.entity.VhNotification;
import com.virtheart.lynvora.entity.vo.NotificationPageVO;
import com.virtheart.lynvora.entity.vo.NotificationVO;
import java.util.List;

/**
 * 站内通知。userId 一律由调用方按会话传进来，接口层不接受路径里的 userId。
 */
public interface NotificationService extends MPJBaseService<VhNotification> {

    /** 分页列表 + 未读数。type 为空表示全部 */
    NotificationPageVO mine(Long userId, String type, Integer pageNum, Integer pageSize);

    /** 未读数：铃铛红点用，轮询或打开页面时刷一次就够 */
    int unreadCount(Long userId);

    void markRead(Long userId, Long id);

    void markAllRead(Long userId);

    void remove(Long userId, Long id);

    /**
     * 发一条通知。所有业务通知的唯一入口。
     *
     * @param bizKey 业务去重键；同一用户同一 bizKey 只落一条（唯一索引挡住，静默跳过）。
     *               传 null 表示不设去重（管理员群发这类）
     * @return true 表示本次新落库；false 表示同 bizKey 已存在、被去重
     */
    boolean push(Long userId, String type, String title, String content, String href, String bizKey);

    /** 一次给多个人发同一条（截止提醒就是这种：一个岗位下所有投递过的人） */
    void pushAll(List<Long> userIds, String type, String title, String content, String href,
                 String bizKey);

}
