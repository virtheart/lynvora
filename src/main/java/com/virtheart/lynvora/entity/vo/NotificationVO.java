package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhNotification;
import java.util.Date;

/**
 * 通知出参。{@code at} 给到分钟：列表里要能看出「刚才」和「三天前」的差别。
 */
public record NotificationVO(Long id, String type, String title, String content, String href,
                             boolean read, Date at) {

    public static NotificationVO of(VhNotification n) {
        return new NotificationVO(n.getId(), n.getType(), n.getTitle(), n.getContent(), n.getHref(),
            Integer.valueOf(1).equals(n.getIsRead()), n.getCreateTime());
    }
}
