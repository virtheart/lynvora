package com.virtheart.lynvora.entity.dto;

import java.math.BigDecimal;

/**
 * 提现申请入参。
 *
 * <p>金额与账号都由用户填；服务端只校验「不超过可提现余额」和「账号格式」，
 * 不做任何自动识别——打款是人工转账，填错了要能原样看到。
 */
public record PartnerPayoutDTO(BigDecimal amount, String accountType, String accountName,
                               String accountNo, String note) {

}
