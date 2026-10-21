package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.entity.VhNotification;
import com.virtheart.lynvora.entity.vo.NotificationPageVO;
import com.virtheart.lynvora.entity.vo.NotificationVO;
import com.virtheart.lynvora.mapper.VhNotificationMapper;
import com.virtheart.lynvora.service.NotificationService;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationServiceImpl extends MPJBaseServiceImpl<VhNotificationMapper, VhNotification>
    implements NotificationService {

    private static final int MAX_PAGE_SIZE = 50;

    @Override
    public NotificationPageVO mine(Long userId, String type, Integer pageNum, Integer pageSize) {
        int current = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int size = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, MAX_PAGE_SIZE);

        var wrapper = Wrappers.<VhNotification>lambdaQuery()
            .eq(VhNotification::getUserId, userId)
            .eq(type != null && !type.isBlank(), VhNotification::getType, type == null ? null : type.trim())
            .orderByDesc(VhNotification::getCreateTime)
            .orderByDesc(VhNotification::getId);
        int total = Math.toIntExact(count(wrapper));
        List<VhNotification> rows = list(wrapper
            .last("LIMIT " + (long) (current - 1) * size + ", " + size));
        List<NotificationVO> items = new ArrayList<>();
        for (VhNotification row : rows) {
            items.add(NotificationVO.of(row));
        }
        return new NotificationPageVO(items, total, unreadCount(userId));
    }

    @Override
    public int unreadCount(Long userId) {
        return Math.toIntExact(count(Wrappers.<VhNotification>lambdaQuery()
            .eq(VhNotification::getUserId, userId)
            .eq(VhNotification::getIsRead, 0)));
    }

    @Override
    public void markRead(Long userId, Long id) {
        VhNotification one = getById(id);
        // 不区分「不存在」和「不是你的」：两者都不该让调用方得到确定答案
        if (one == null || !userId.equals(one.getUserId())) {
            return;
        }
        if (Integer.valueOf(1).equals(one.getIsRead())) {
            return;
        }
        update(Wrappers.<VhNotification>lambdaUpdate()
            .eq(VhNotification::getId, id)
            .set(VhNotification::getIsRead, 1));
    }

    @Override
    public void markAllRead(Long userId) {
        update(Wrappers.<VhNotification>lambdaUpdate()
            .eq(VhNotification::getUserId, userId)
            .eq(VhNotification::getIsRead, 0)
            .set(VhNotification::getIsRead, 1));
    }

    @Override
    public void remove(Long userId, Long id) {
        VhNotification one = getById(id);
        if (one == null || !userId.equals(one.getUserId())) {
            return;
        }
        removeById(id);
    }

    @Override
    public boolean push(Long userId, String type, String title, String content, String href,
                        String bizKey) {
        VhNotification n = new VhNotification();
        n.setUserId(userId);
        n.setType(type);
        n.setTitle(title);
        n.setContent(content);
        n.setHref(href);
        n.setBizKey(bizKey);
        n.setIsRead(0);
        n.setCreateTime(new Date());
        try {
            save(n);
            return true;
        } catch (DuplicateKeyException ex) {
            // 同一业务事件已经发过：静默跳过，这不是错误
            log.debug("通知已存在，跳过: userId={} bizKey={}", userId, bizKey);
            return false;
        }
    }

    @Override
    public void pushAll(List<Long> userIds, String type, String title, String content, String href,
                        String bizKey) {
        if (userIds == null || userIds.isEmpty()) {
            return;
        }
        for (Long userId : userIds) {
            // 群发共用一个 bizKey 前缀，但唯一键是按人的，所以要拼上 userId
            push(userId, type, title, content, href,
                bizKey == null ? null : bizKey + ":" + userId);
        }
    }

}
