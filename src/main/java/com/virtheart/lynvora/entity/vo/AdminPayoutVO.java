package com.virtheart.lynvora.entity.vo;

import java.math.BigDecimal;
import java.util.Date;

/**
 * 后台提现台账行。
 *
 * <p>账号给全量：运营要照着转账，脱敏了就干不了活；这个接口只对管理员开放。
 */
public record AdminPayoutVO(Long id, String payoutNo, Long partnerId, String partnerNickname,
                            String inviteCode, BigDecimal amount, String accountType,
                            String accountName, String accountNo, String status,
                            String rejectReason, Long operatorId, Date paidTime, Date createTime) {

}
