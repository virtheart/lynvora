package com.virtheart.lynvora.entity.vo;

import java.util.Date;

/**
 * 我的会员出参。
 *
 * @param active      是否仍在有效期内（status=1 且未到期），由服务端算好，前端不重复判断时钟
 * @param renewRemind 是否接收到期提醒：站内信始终发，邮件/短信仅在已绑定邮箱/手机号时发；不会自动扣款
 */
public record MembershipVO(Long id, Long planId, String planCode, String planName, Date startTime, Date endTime,
                           boolean active, boolean renewRemind) {
}
