package com.virtheart.lynvora.entity.dto;

import com.virtheart.lynvora.entity.vo.OrderVO;

/**
 * 下单出参：订单号 + 渠道对应的支付凭据，三者互斥，按渠道取用。
 *
 * <ul>
 *   <li>alipay：{@code paymentHtml} 是网关返回的自动提交表单，前端渲染后 submit，
 *       <b>不能当 URL 跳转</b>——那是字符串不是地址</li>
 *   <li>wechat + pc：{@code codeUrl} 是二维码链接（weixin://），前端转二维码展示，有效期 2 小时</li>
 *   <li>wechat + wap：{@code h5Url} 是收银台跳转链接，整串直接跳，禁止截断改写，有效期 5 分钟</li>
 * </ul>
 */
public record OrderCreateVO(OrderVO order, String paymentHtml, String codeUrl, String h5Url) {
}
