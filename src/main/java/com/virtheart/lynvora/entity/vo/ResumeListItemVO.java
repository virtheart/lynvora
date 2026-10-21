package com.virtheart.lynvora.entity.vo;

import java.util.Date;

/**
 * 列表项。{@code data}/{@code presentation}/{@code templateSnapshot} 是缩略图现场渲染所需的最小集合：
 * 首版没有服务端排版引擎，不能用一张缩略图 URL 代替。
 */
public record ResumeListItemVO(Long id, String title, Long templateId, String templateName,
                               Long targetPositionId, String targetPositionLabel, int versionCount,
                               boolean draftDirty, boolean editable, Date createTime, Date updateTime,
                               Object data, Object presentation, Object templateSnapshot, String photoUrl) {
}
