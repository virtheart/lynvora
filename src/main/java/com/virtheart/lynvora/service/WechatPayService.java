package com.virtheart.lynvora.service;

import com.virtheart.lynvora.entity.VhOrder;
import java.math.BigDecimal;
import java.util.Map;

/**
 * 微信支付能力封装（APIv3 + 微信支付公钥模式）。参数全部来自 vh_pay_channel，
 * 代码里不出现任何密钥字面量；参数未配置时渠道开关为关，页面不展示微信入口。
 *
 * <p>两条产品线（对应官方《开发指引》）：
 * <ul>
 *   <li>Native 支付：PC 端扫码，下单拿 {@code code_url} 交前端转二维码，有效期 2 小时</li>
 *   <li>H5 支付：手机浏览器，下单拿 {@code h5_url} 直接跳转，有效期 5 分钟，
 *       只允许追加 {@code redirect_url} 一个参数，禁止拼其他参数或篡改</li>
 * </ul>
 *
 * <p>签名/验签遵循 APIv3 通用规则：请求用商户 API 证书私钥做 SHA256withRSA，
 * 应答与回调用微信支付公钥验签，回调报文再用 APIv3 密钥做 AES-256-GCM 解密。
 */
public interface WechatPayService {

    /**
     * Native 下单，返回二维码链接。
     *
     * @param clientIp 用户终端 IP（scene_info 必填）
     */
    String createNative(VhOrder order, String subject, String clientIp);

    /**
     * H5 下单，返回支付跳转链接（已按配置拼接 redirect_url，前端整串直接跳，不要再加工）。
     */
    String createH5(VhOrder order, String subject, String clientIp);

    /**
     * 校验支付成功回调：公钥验签 → APIv3 密钥解密 → 关键字段提取。
     *
     * <p>金额与本地订单的比对在调用方做——只有那里拿得到订单金额。
     *
     * @param headers 回调请求头（Wechatpay-Timestamp/Nonce/Signature/Serial）
     * @param body    回调原始报文（验签必须用原始主体，框架不得篡改）
     * @return 验签与解析结果，永不为 null
     */
    NotifyResult verifyNotify(Map<String, String> headers, String body);

    /**
     * 原路退款（POST /v3/refund/domestic/refunds）。
     *
     * <p>微信退款是异步的：接口返回 PROCESSING 时钱还没到用户账上，需要轮询查询接口
     * 或等退款回调；返回 SUCCESS 才算完成。这里的返回值只表达「渠道是否受理 + 当前状态」，
     * 账面回收权益要等状态到 SUCCESS 才做。
     *
     * @param refundNo 商户退款单号，微信侧唯一，重试必须复用同一个号
     */
    WechatRefund refund(VhOrder order, String refundNo, BigDecimal amount, String reason);

    /** 查询退款（GET /v3/refund/domestic/refunds/{out_refund_no}） */
    WechatRefund queryRefund(String refundNo);

    /**
     * 退款结果。
     *
     * @param accepted 渠道是否受理（HTTP 2xx 且状态不是 CLOSED/ABNORMAL）
     * @param status   SUCCESS / PROCESSING / CLOSED / ABNORMAL；请求失败时为 null
     */
    record WechatRefund(boolean accepted, String status, String refundId, long refundFen,
                        String errorCode, String errorMsg) {
    }

    /**
     * 主动查询交易状态（回调丢失时的兜底，官方「支付回调和查单实现指引」要求的双保险之一）。
     *
     * @return SUCCESS / NOTPAY / CLOSED / REFUND 等 trade_state；查不到返回 null
     */
    String queryTradeState(String orderNo);

    /** 回调解密后的规范化交易信息 */
    record WechatTransaction(String orderNo, String transactionId, String tradeState,
                             long totalFen, String payerOpenid, String successTime) {
    }

    /**
     * 回调校验结果。
     *
     * @param signatureValid 公钥验签是否通过；不通过必须回 failure 让微信重发
     * @param paymentSuccess 是否为支付成功事件（TRANSACTION.SUCCESS）
     * @param transaction    解密出的交易信息；非支付成功事件为 null
     */
    record NotifyResult(boolean signatureValid, boolean paymentSuccess, WechatTransaction transaction) {
    }
}
