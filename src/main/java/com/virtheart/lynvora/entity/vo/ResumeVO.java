package com.virtheart.lynvora.entity.vo;

import java.util.Date;

/** 简历详情：当前草稿 + 额度状态。 */
public record ResumeVO(Long id, String title, Long templateId, String templateName,
                       Long targetPositionId, String targetPositionLabel, int revision,
                       int versionCount, boolean draftDirty, boolean editable,
                       Object data, Object presentation, Object templateSnapshot,
                       String photoUrl, ResumeQuotaVO quota, Date createTime, Date updateTime) {
}
