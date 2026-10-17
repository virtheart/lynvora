package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhAgentCredit;
import java.math.BigDecimal;
import java.util.Date;

/** 一条额度流水。{@code changeCredits} 正数为获得、负数为消耗 */
public record CreditEntryVO(Long id, Integer changeCredits, String kind, BigDecimal amountYuan, String remark,
                            Date createTime) {

    public static CreditEntryVO of(VhAgentCredit credit) {
        return new CreditEntryVO(credit.getId(), credit.getChangeCredits(), credit.getKind(),
            credit.getAmountYuan(), credit.getRemark(), credit.getCreateTime());
    }
}
