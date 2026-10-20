package com.virtheart.lynvora.entity.vo;

import java.math.BigDecimal;
import java.util.Date;

/**
 * 伙伴自己的佣金流水。不下发买家身份，只给订单号（自己的面板里看一眼即可）。
 */
public record PartnerCommissionVO(Long id, String orderNo, String orderKind, BigDecimal orderAmount,
                                  BigDecimal rate, BigDecimal amount, String status,
                                  Date settleTime, Date createTime) {

}
