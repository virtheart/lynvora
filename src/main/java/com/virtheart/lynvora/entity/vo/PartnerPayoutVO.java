package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhPartnerPayout;
import java.math.BigDecimal;
import java.util.Date;

/** 伙伴自己的提现记录：账号脱敏，金额与状态照实展示 */
public record PartnerPayoutVO(String payoutNo, BigDecimal amount, String accountType,
                              String accountMasked, String status, String rejectReason,
                              Date paidTime, Date createTime) {

    public static PartnerPayoutVO of(VhPartnerPayout payout) {
        return new PartnerPayoutVO(payout.getPayoutNo(), payout.getAmount(),
            payout.getAccountType(), mask(payout.getAccountNo()), payout.getStatus(),
            payout.getRejectReason(), payout.getPaidTime(), payout.getCreateTime());
    }

    /** 只留前 3 后 4：本人知道完整账号，界面上没必要再暴露一遍 */
    static String mask(String accountNo) {
        if (accountNo == null || accountNo.length() <= 7) {
            return accountNo == null ? "" : "****";
        }
        return accountNo.substring(0, 3) + "****" + accountNo.substring(accountNo.length() - 4);
    }
}
