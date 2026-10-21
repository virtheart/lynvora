package com.virtheart.lynvora.entity.vo;

import java.util.Date;

/** 历史版本详情：只读，可预览、打印、回退。 */
public record ResumeVersionVO(Long id, int versionNo, String changeType, String changeSummary,
                              Integer sourceVersionNo, Date createTime, Long templateId,
                              String templateName, Object data, Object presentation,
                              Object templateSnapshot, String photoUrl) {
}
