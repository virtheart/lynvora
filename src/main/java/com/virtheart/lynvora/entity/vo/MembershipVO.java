package com.virtheart.lynvora.entity.vo;

import java.util.Date;

/**
 * 我的会员出参。
 *
 * @param active    是否仍在有效期内（status=1 且未到期），由服务端算好，前端不重复判断时钟
 * @param autoRenew 用户开通时选的「到期自动续订」；到期前系统会备好续费订单并通知
 */
public record MembershipVO(Long id, Long planId, String planCode, String planName, Date startTime, Date endTime,
                           boolean active, boolean autoRenew) {
}
