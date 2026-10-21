package com.virtheart.lynvora.entity.vo;

import java.util.List;

/** 我的简历页一次拿齐卡列表与额度：额度条和卡片同屏，不该再发第二个请求。 */
public record ResumeListVO(ResumeQuotaVO quota, List<ResumeListItemVO> resumes) {
}
