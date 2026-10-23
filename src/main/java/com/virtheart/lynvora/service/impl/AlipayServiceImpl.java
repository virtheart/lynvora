package com.virtheart.lynvora.service.impl;

import com.alipay.api.AlipayApiException;
import com.alipay.api.AlipayClient;
import com.alipay.api.AlipayConfig;
import com.alipay.api.DefaultAlipayClient;
import com.alipay.api.domain.AlipayTradePagePayModel;
import com.alipay.api.domain.AlipayTradeFastpayRefundQueryModel;
import com.alipay.api.domain.AlipayTradeRefundModel;
import com.alipay.api.domain.AlipayTradeQueryModel;
import com.alipay.api.domain.AlipayTradeWapPayModel;
import com.alipay.api.internal.util.AlipaySignature;
import com.alipay.api.request.AlipayTradePagePayRequest;
import com.alipay.api.request.AlipayTradeFastpayRefundQueryRequest;
import com.alipay.api.request.AlipayTradeRefundRequest;
import com.alipay.api.request.AlipayTradeQueryRequest;
import com.alipay.api.request.AlipayTradeWapPayRequest;
import com.alipay.api.response.AlipayTradeQueryResponse;
import com.alipay.api.response.AlipayTradeFastpayRefundQueryResponse;
import com.alipay.api.response.AlipayTradeRefundResponse;
import com.virtheart.lynvora.core.order.OrderTimeout;
import com.virtheart.lynvora.entity.VhOrder;
import com.virtheart.lynvora.service.AlipayService;
import com.virtheart.lynvora.service.VhPayChannelService;
import jakarta.annotation.PostConstruct;
import java.math.BigDecimal;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.stereotype.Service;

/**
 * 支付宝接入实现。
 *
 * <p>密钥与网关按请求现读（vh_pay_channel 可运行时改），不缓存 client——缓存了改配置就不生效，
 * 而每次下单多读一次参数表的代价可以忽略。
 */
@Slf4j
@Service
@RequiredArgsConstructor
// 启动日志要读 vh_pay_channel，必须等 Flyway 迁移跑完；否则空库首启会在建表之前查表
@DependsOnDatabaseInitialization
public class AlipayServiceImpl implements AlipayService {

    private static final String SCENE_PC = "pc";
    private static final String SCENE_WAP = "wap";

    /** 电脑网站支付产品码 */
    private static final String PRODUCT_PAGE = "FAST_INSTANT_TRADE_PAY";
    /** 手机网站支付产品码 */
    private static final String PRODUCT_WAP = "QUICK_WAP_WAY";

    private final VhPayChannelService payChannelService;

    @PostConstruct
    public void logStartupState() {
        boolean enabled = payChannelService.enabled("alipay");
        log.info("支付宝渠道: {}", enabled ? "已启用（沙箱/生产以网关地址为准）" : "未启用或参数不完整");
    }

    @Override
    public String pagePay(VhOrder order, String subject, String scene) {
        Map<String, String> params = payChannelService.paramsOf("alipay");
        String notifyUrl = params.get("notify_url");
        String returnUrl = params.get("return_url");
        try {
            AlipayClient client = clientOf(params);
            // 沙箱/生产都由网关地址决定；金额两位小数，标题截断——支付宝对 subject 长度敏感
            String amount = order.getAmountYuan().setScale(2, BigDecimal.ROUND_HALF_UP).toPlainString();
            String body = subject.length() > 64 ? subject.substring(0, 64) : subject;

            if (SCENE_WAP.equals(scene)) {
                AlipayTradeWapPayRequest request = new AlipayTradeWapPayRequest();
                request.setNotifyUrl(notifyUrl);
                request.setReturnUrl(returnUrl);
                AlipayTradeWapPayModel model = new AlipayTradeWapPayModel();
                model.setOutTradeNo(order.getOrderNo());
                model.setTotalAmount(amount);
                model.setSubject(body);
                model.setProductCode(PRODUCT_WAP);
                // 绝对超时时刻：支付宝默认 15 天，不显式传的话本地关单后用户还能继续付
                model.setTimeExpire(OrderTimeout.alipayExpire(order.getCreateTime()));
                // 用户付款中途退出：回订单页而不是留在支付宝里出不去
                model.setQuitUrl(returnUrl);
                request.setBizModel(model);
                return client.pageExecute(request, "POST").getBody();
            }

            AlipayTradePagePayRequest request = new AlipayTradePagePayRequest();
            request.setNotifyUrl(notifyUrl);
            request.setReturnUrl(returnUrl);
            AlipayTradePagePayModel model = new AlipayTradePagePayModel();
            model.setOutTradeNo(order.getOrderNo());
            model.setTotalAmount(amount);
            model.setSubject(body);
            model.setProductCode(PRODUCT_PAGE);
            // 与手机网站支付同一口径：24 小时后必须重新下单才能支付
            model.setTimeExpire(OrderTimeout.alipayExpire(order.getCreateTime()));
            request.setBizModel(model);
            return client.pageExecute(request, "POST").getBody();
        } catch (AlipayApiException ex) {
            // 密钥只在服务端：这里只记错误码与简短原因，绝不打印请求体（含签名参数与密钥上下文）
            log.error("支付宝下单失败: orderNo={} scene={} code={} msg={}",
                order.getOrderNo(), scene, ex.getErrCode(), ex.getErrMsg());
            throw new com.virtheart.lynvora.core.exception.BizException(502, "支付渠道暂时不可用，请稍后重试");
        } catch (RuntimeException ex) {
            // SDK 把签名/网络异常包成 RuntimeException（私钥格式不对、网关连不上都走这条）
            log.error("支付宝下单调用异常: orderNo={} msg={}", order.getOrderNo(), ex.getMessage(), ex);
            throw new com.virtheart.lynvora.core.exception.BizException(502, "支付渠道暂时不可用，请稍后重试");
        }
    }

    @Override
    public AlipayNotify verifyNotify(Map<String, String> params) {
        Map<String, String> channel = payChannelService.paramsOf("alipay");
        try {
            // 验签先行：不验签的通知等于任何人都能伪造一笔「已付款」
            boolean ok = AlipaySignature.rsaCheckV1(params, channel.get("alipay_public_key"), "UTF-8", "RSA2");
            if (!ok) {
                log.warn("支付宝异步通知验签失败: orderNo={}", params.get("out_trade_no"));
                return null;
            }
        } catch (AlipayApiException ex) {
            log.error("支付宝异步通知验签异常: {}", ex.getErrMsg(), ex);
            return null;
        } catch (RuntimeException ex) {
            // 验签本身抛异常（公钥格式不对等）等同验不过：返回 null 让调用方按失败处理，
            // 别把异常漏成 500——异步通知收到 500 会被支付宝反复重推
            log.error("支付宝异步通知验签调用异常: {}", ex.getMessage(), ex);
            return null;
        }

        // 验签只证明「是支付宝签的」：同一个支付宝公钥可能服务多个应用，
        // 还要核对通知归属的 app_id，否则别人应用的通知也会被当成我们的订单
        String expectedAppId = channel.get("app_id");
        String notifyAppId = params.get("app_id");
        if (expectedAppId != null && !expectedAppId.isBlank()
            && !expectedAppId.equals(notifyAppId)) {
            log.warn("支付宝异步通知 app_id 不匹配: notify={} expected={}", notifyAppId, expectedAppId);
            return null;
        }

        // 关键参数与本地订单比对在调用方（OrderService）做：那里才拿得到订单金额
        String orderNo = params.get("out_trade_no");
        String tradeNo = params.get("trade_no");
        String tradeStatus = params.get("trade_status");
        String totalAmount = params.get("total_amount");
        String buyerId = params.get("buyer_id");
        // 支付成功时间以渠道为准：按入账时刻记会让 23:58 付款的单落到第二天
        String gmtPayment = params.get("gmt_payment");
        if (orderNo == null || tradeNo == null || tradeStatus == null || totalAmount == null) {
            log.warn("支付宝异步通知缺关键参数: {}", params.keySet());
            return null;
        }
        return new AlipayNotify(orderNo, tradeNo, tradeStatus, totalAmount, buyerId, gmtPayment);
    }

    @Override
    public String queryTradeStatus(String orderNo) {
        Map<String, String> params = payChannelService.paramsOf("alipay");
        try {
            AlipayClient client = clientOf(params);
            AlipayTradeQueryRequest request = new AlipayTradeQueryRequest();
            AlipayTradeQueryModel model = new AlipayTradeQueryModel();
            model.setOutTradeNo(orderNo);
            request.setBizModel(model);
            AlipayTradeQueryResponse response = client.execute(request);
            if (!response.isSuccess()) {
                log.warn("支付宝交易查询未成功: orderNo={} code={} subCode={}",
                    orderNo, response.getCode(), response.getSubCode());
                return null;
            }
            return response.getTradeStatus();
        } catch (AlipayApiException ex) {
            log.error("支付宝交易查询异常: orderNo={} msg={}", orderNo, ex.getErrMsg(), ex);
            return null;
        } catch (RuntimeException ex) {
            // 查询是轮询路径：SDK 包一层 RuntimeException 也不能漏成 500，
            // 返回 null 让轮询继续，下次再查
            log.error("支付宝交易查询调用异常: orderNo={} msg={}", orderNo, ex.getMessage(), ex);
            return null;
        }
    }

    @Override
    public String queryRefundStatus(String orderNo, String refundNo) {
        Map<String, String> params = payChannelService.paramsOf("alipay");
        try {
            AlipayTradeFastpayRefundQueryRequest request = new AlipayTradeFastpayRefundQueryRequest();
            AlipayTradeFastpayRefundQueryModel model = new AlipayTradeFastpayRefundQueryModel();
            model.setOutTradeNo(orderNo);
            model.setOutRequestNo(refundNo);
            request.setBizModel(model);
            AlipayTradeFastpayRefundQueryResponse response = clientOf(params).execute(request);
            if (!response.isSuccess()) {
                log.info("支付宝退款查询未命中: orderNo={} refundNo={} code={}",
                    orderNo, refundNo, response.getSubCode());
                return null;
            }
            return response.getRefundStatus();
        } catch (AlipayApiException | RuntimeException ex) {
            log.warn("支付宝退款查询异常: orderNo={} refundNo={} msg={}", orderNo, refundNo,
                ex instanceof AlipayApiException api ? api.getErrMsg() : ex.getMessage());
            return null;
        }
    }

    @Override
    public AlipayRefund refund(VhOrder order, String refundNo, BigDecimal amount, String reason) {
        Map<String, String> params = payChannelService.paramsOf("alipay");
        try {
            AlipayClient client = clientOf(params);
            AlipayTradeRefundRequest request = new AlipayTradeRefundRequest();
            AlipayTradeRefundModel model = new AlipayTradeRefundModel();
            // 全额退款：金额由订单实付算出，退款单号做 out_request_no，重试同一笔不会退两次
            model.setOutTradeNo(order.getOrderNo());
            model.setRefundAmount(amount.setScale(2, BigDecimal.ROUND_HALF_UP).toPlainString());
            model.setOutRequestNo(refundNo);
            if (reason != null && !reason.isBlank()) {
                model.setRefundReason(reason.length() > 256 ? reason.substring(0, 256) : reason);
            }
            request.setBizModel(model);
            AlipayTradeRefundResponse response = client.execute(request);
            if (!response.isSuccess()) {
                String code = response.getSubCode() == null ? response.getCode() : response.getSubCode();
                String msg = response.getSubMsg() == null ? response.getMsg() : response.getSubMsg();
                log.warn("支付宝退款未成功: orderNo={} refundNo={} code={} msg={}",
                    order.getOrderNo(), refundNo, code, msg);
                return new AlipayRefund(false, null, null, null, code, msg);
            }
            return new AlipayRefund(true, response.getTradeNo(), response.getRefundFee(),
                response.getFundChange(), null, null);
        } catch (AlipayApiException ex) {
            log.error("支付宝退款异常: orderNo={} refundNo={} code={} msg={}",
                order.getOrderNo(), refundNo, ex.getErrCode(), ex.getErrMsg());
            String msg = ex.getErrMsg() == null ? "退款请求失败" : ex.getErrMsg();
            if (msg.contains("私钥") || msg.contains("签名")) {
                msg = "支付渠道密钥配置有误，退款未发出";
            }
            return new AlipayRefund(false, null, null, null, ex.getErrCode(), msg);
        } catch (RuntimeException ex) {
            log.error("支付宝退款调用异常: orderNo={} refundNo={} msg={}",
                order.getOrderNo(), refundNo, ex.getMessage(), ex);
            return new AlipayRefund(false, null, null, null, "CLIENT_ERROR", "退款请求未发出，请稍后重试");
        }
    }

    private AlipayClient clientOf(Map<String, String> params) throws AlipayApiException {
        AlipayConfig config = new AlipayConfig();
        config.setServerUrl(params.get("gateway"));
        config.setAppId(params.get("app_id"));
        // JAVA 用 PKCS#8 的应用私钥原始值：不加 PEM 头尾、不转格式、不重新编码
        config.setPrivateKey(params.get("private_key"));
        config.setAlipayPublicKey(params.get("alipay_public_key"));
        config.setFormat("json");
        config.setCharset("UTF-8");
        config.setSignType("RSA2");
        return new DefaultAlipayClient(config);
    }

    /** 支付宝要求 yyyy-MM-dd HH:mm:ss，不是 ISO 格式 */
    static String alipayTimestamp(Date date) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(date);
    }
}
