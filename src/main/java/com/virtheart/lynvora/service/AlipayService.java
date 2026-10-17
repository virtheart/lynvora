package com.virtheart.lynvora.service;

import com.virtheart.lynvora.entity.VhOrder;
import java.util.Map;

/**
 * 支付宝能力封装。密钥全部来自 vh_pay_channel，代码里不出现任何密钥字面量。
 *
 * <p>两条产品线：
 * <ul>
 *   <li>电脑网站支付 {@code alipay.trade.page.pay}（productCode FAST_INSTANT_TRADE_PAY）</li>
 *   <li>手机网站支付 {@code alipay.trade.wap.pay}（productCode QUICK_WAP_WAY，支持 quitUrl）</li>
 * </ul>
 *
 * <p>页面跳转类接口必须用 SDK 的 {@code pageExecute}：{@code exec} 返回的是 JSON，
 * 拿不到支付表单——这是最常见的集成错误。
 */
public interface AlipayService {

    /**
     * 下单并取支付表单 HTML。
     *
     * @param scene pc 电脑网站支付 / wap 手机网站支付
     * @return 自动提交的 HTML 表单字符串，前端渲染后 submit
     */
    String pagePay(VhOrder order, String subject, String scene);

    /**
     * 校验异步通知：验签 + 校验关键参数。
     *
     * @return 规范化后的通知；验签不通过返回 null（调用方应直接回 failure）
     */
    AlipayNotify verifyNotify(Map<String, String> params);

    /**
     * 主动查询交易状态（异步通知的兜底：网络抖动、通知丢失时靠它对齐状态）。
     *
     * @return TRADE_SUCCESS / TRADE_FINISHED / WAIT_BUYER_PAY / TRADE_CLOSED；查不到返回 null
     */
    String queryTradeStatus(String orderNo);

    /** 异步通知的规范化结果 */
    record AlipayNotify(String orderNo, String tradeNo, String tradeStatus, String totalAmount,
                        String buyerId) {
    }
}
