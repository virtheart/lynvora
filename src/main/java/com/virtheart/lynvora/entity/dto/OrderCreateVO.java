package com.virtheart.lynvora.entity.dto;

import com.virtheart.lynvora.entity.vo.OrderVO;

/**
 * 下单出参：订单号 + 支付表单 HTML。
 *
 * <p>{@code paymentHtml} 是支付宝网关返回的自动提交表单（pageExecute 的产物），
 * 前端必须把它渲染进页面并 submit，**不能当 URL 跳转**——那是字符串不是地址。
 */
public record OrderCreateVO(OrderVO order, String paymentHtml) {
}
