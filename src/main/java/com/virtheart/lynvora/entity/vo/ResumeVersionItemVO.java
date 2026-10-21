package com.virtheart.lynvora.entity.vo;

import java.util.Date;

/** 版本列表项：不返回正文，正文在版本详情里取。 */
public record ResumeVersionItemVO(int versionNo, String changeType, String changeSummary,
                                  Integer sourceVersionNo, Date createTime, boolean latest) {
}
