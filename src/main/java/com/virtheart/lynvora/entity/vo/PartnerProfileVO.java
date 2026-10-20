package com.virtheart.lynvora.entity.vo;

import java.math.BigDecimal;

/**
 * 推广伙伴个人面板。统计口径在服务端算好，前端不自己汇总。
 *
 * @param inviteCode        6 位邀请码；首次访问推广页时生成
 * @param level             1/2/3
 * @param levelName         推广达人 / 金牌伙伴 / 城市合伙人
 * @param rate              当前等级返佣比例，0.2000 = 20%
 * @param nextLevelInvites  距下一等级还差几位有效邀请；最高等级为 0
 * @param inviteCount       累计有效邀请（被邀请人注册成功即计入）
 * @param pendingAmount     待结算佣金
 * @param settledAmount     已结算佣金
 * @param totalAmount       累计佣金（含待结算，不含已冲正）
 * @param availableAmount   可提现 = 已结算 - 已申请提现（含待打款与已打款）
 * @param withdrawnAmount   已打款金额
 * @param minPayout         单笔最低提现金额
 */
public record PartnerProfileVO(String inviteCode, int level, String levelName, BigDecimal rate,
                               int nextLevelInvites, int inviteCount,
                               BigDecimal pendingAmount, BigDecimal settledAmount,
                               BigDecimal totalAmount, BigDecimal availableAmount,
                               BigDecimal withdrawnAmount, BigDecimal minPayout) {

}
