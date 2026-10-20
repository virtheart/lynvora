package com.virtheart.lynvora.entity.vo;

import java.math.BigDecimal;
import java.util.Date;

/**
 * 后台伙伴列表行。
 */
public record PartnerAdminVO(Long userId, String nickname, String inviteCode, Integer status,
                             int inviteCount, BigDecimal pendingAmount, BigDecimal settledAmount,
                             BigDecimal totalAmount, Date createTime) {

}
