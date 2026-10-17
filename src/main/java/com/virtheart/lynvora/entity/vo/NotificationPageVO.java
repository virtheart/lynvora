package com.virtheart.lynvora.entity.vo;

import java.util.List;

/**
 * 通知分页出参。未读数跟列表一起出，省掉铃铛第二次请求。
 */
public record NotificationPageVO(List<NotificationVO> items, int total, int unread) {
}
