package com.virtheart.lynvora.entity.vo;

import java.math.BigDecimal;
import java.util.Date;

/**
 * 后台佣金流水行：带双方昵称，便于运营核对。
 */
public record CommissionAdminVO(Long id, String inviteCode, String partnerNickname,
                                String buyerNickname, String orderNo, String orderKind,
                                BigDecimal orderAmount, BigDecimal rate, BigDecimal amount,
                                String status, Date settleTime, Date createTime) {

}
