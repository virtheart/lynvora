package com.virtheart.lynvora.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.entity.VhOrder;
import com.virtheart.lynvora.service.VhPayChannelService;
import com.virtheart.lynvora.service.WechatPayService;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 微信支付 APIv3 实现（普通商户直连 + 微信支付公钥验签）。
 *
 * <p>实现严格按官方文档：请求签名串「方法\n路径\n时间戳\n随机串\n报文\n」用商户私钥
 * SHA256withRSA 签名；应答/回调用微信支付公钥验签（串 = 时间戳\n随机串\n报文\n）；
 * 回调报文再用 APIv3 密钥做 AEAD_AES_256_GCM 解密。参数按请求现读 vh_pay_channel，
 * 后台改配置即时生效。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WechatPayServiceImpl implements WechatPayService {

    private static final String HOST = "https://api.mch.weixin.qq.com";
    private static final String NATIVE_PATH = "/v3/pay/transactions/native";
    private static final String H5_PATH = "/v3/pay/transactions/h5";
    private static final String AUTH_PREFIX = "WECHATPAY2-SHA256-RSA2048";

    private static final DateTimeFormatter RFC3339 =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'+08:00'");

    /** 与 OrderServiceImpl 的订单超时一致：渠道侧到点也拒绝支付，避免本地关单后用户还能付款 */
    private static final Duration ORDER_TTL = Duration.ofMinutes(30);

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final ObjectMapper JSON = new ObjectMapper();

    private final VhPayChannelService payChannelService;

    private final HttpClient http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build();

    @Override
    public String createNative(VhOrder order, String subject, String clientIp) {
        Map<String, Object> body = commonBody(order, subject);
        body.put("scene_info", sceneInfo(clientIp));
        JsonNode resp = postJson(NATIVE_PATH, body, order.getOrderNo());
        String codeUrl = resp.path("code_url").asText(null);
        if (codeUrl == null || codeUrl.isBlank()) {
            log.error("微信 Native 下单未返回 code_url: orderNo={}", order.getOrderNo());
            throw new BizException(502, "支付渠道暂时不可用，请稍后重试");
        }
        return codeUrl;
    }

    @Override
    public String createH5(VhOrder order, String subject, String clientIp) {
        Map<String, Object> body = commonBody(order, subject);
        Map<String, Object> scene = sceneInfo(clientIp);
        // H5 必填 h5_info：Wap 场景；app_url 官方建议传发起支付的页面
        Map<String, Object> h5Info = new HashMap<>();
        h5Info.put("type", "Wap");
        scene.put("h5_info", h5Info);
        body.put("scene_info", scene);
        JsonNode resp = postJson(H5_PATH, body, order.getOrderNo());
        String h5Url = resp.path("h5_url").asText(null);
        if (h5Url == null || h5Url.isBlank()) {
            log.error("微信 H5 下单未返回 h5_url: orderNo={}", order.getOrderNo());
            throw new BizException(502, "支付渠道暂时不可用，请稍后重试");
        }
        // 官方规则：h5_url 只允许追加 redirect_url 一个参数，用于支付后返回指定页面
        String returnUrl = payChannelService.paramsOf("wechat").get("return_url");
        if (returnUrl != null && !returnUrl.isBlank()) {
            h5Url += "&redirect_url=" + URLEncoder.encode(returnUrl, StandardCharsets.UTF_8);
        }
        return h5Url;
    }

    @Override
    public NotifyResult verifyNotify(Map<String, String> headers, String body) {
        Map<String, String> params = payChannelService.paramsOf("wechat");
        String timestamp = headers.get("Wechatpay-Timestamp");
        String nonce = headers.get("Wechatpay-Nonce");
        String signature = headers.get("Wechatpay-Signature");
        String serial = headers.get("Wechatpay-Serial");
        if (timestamp == null || nonce == null || signature == null || serial == null) {
            log.warn("微信回调缺验签头: {}", headers.keySet());
            return new NotifyResult(false, false, null);
        }
        // 只支持微信支付公钥模式：序列号必须是 PUB_KEY_ID_ 前缀且与配置一致，
        // 对不上说明是平台证书模式或伪造请求，一律拒绝
        if (!serial.equals(params.get("public_key_id"))) {
            log.warn("微信回调序列号与配置的公钥 ID 不一致: serial={}", serial);
            return new NotifyResult(false, false, null);
        }
        String message = timestamp + "\n" + nonce + "\n" + body + "\n";
        try {
            if (!verify(parsePublicKey(params.get("public_key")), message, signature)) {
                log.warn("微信回调验签失败");
                return new NotifyResult(false, false, null);
            }
        } catch (Exception ex) {
            log.error("微信回调验签异常: {}", ex.getMessage());
            return new NotifyResult(false, false, null);
        }

        try {
            JsonNode root = JSON.readTree(body);
            // 官方规则：只处理支付成功事件；其他事件验签通过后直接应答成功，不做业务
            if (!"TRANSACTION.SUCCESS".equals(root.path("event_type").asText())) {
                return new NotifyResult(true, false, null);
            }
            JsonNode resource = root.path("resource");
            String plaintext = aesGcmDecrypt(params.get("api_v3_key"),
                resource.path("associated_data").asText(""),
                resource.path("nonce").asText(),
                resource.path("ciphertext").asText());
            JsonNode tx = JSON.readTree(plaintext);
            // 解密报文的 trade_state 也要确认是 SUCCESS：事件名与交易状态双确认，不裸信字段
            if (!"SUCCESS".equals(tx.path("trade_state").asText())) {
                log.warn("微信回调事件为成功但交易状态非 SUCCESS: {}",
                    tx.path("trade_state").asText());
                return new NotifyResult(true, false, null);
            }
            return new NotifyResult(true, true, new WechatTransaction(
                tx.path("out_trade_no").asText(null),
                tx.path("transaction_id").asText(null),
                tx.path("trade_state").asText(),
                tx.path("amount").path("total").asLong(-1),
                tx.path("payer").path("openid").asText(null)));
        } catch (Exception ex) {
            log.error("微信回调解密/解析失败: {}", ex.getMessage());
            return new NotifyResult(true, false, null);
        }
    }

    @Override
    public String queryTradeState(String orderNo) {
        Map<String, String> params = payChannelService.paramsOf("wechat");
        String path = "/v3/pay/transactions/out-trade-no/" + orderNo
            + "?mchid=" + params.get("mch_id");
        try {
            JsonNode resp = getJson(path, orderNo);
            return resp.path("trade_state").asText(null);
        } catch (BizException ex) {
            // 订单不存在（ORDER_NOT_EXIST）：未支付且微信侧无记录，视作未支付
            log.info("微信查单未命中: orderNo={} msg={}", orderNo, ex.getMessage());
            return null;
        } catch (Exception ex) {
            log.error("微信查单异常: orderNo={} msg={}", orderNo, ex.getMessage());
            return null;
        }
    }

    /* ===== 下单公共体 ===== */

    private Map<String, Object> commonBody(VhOrder order, String subject) {
        Map<String, String> params = payChannelService.paramsOf("wechat");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("appid", params.get("app_id"));
        body.put("mchid", params.get("mch_id"));
        body.put("description", subject.length() > 127 ? subject.substring(0, 127) : subject);
        body.put("out_trade_no", order.getOrderNo());
        // 本地 30 分钟关单，渠道侧同样到点拒付：两边口径一致才不会有「关单后还能付款」的资损窗口
        body.put("time_expire", RFC3339.format(expireAt(order)));
        body.put("notify_url", params.get("notify_url"));
        body.put("amount", Map.of(
            "total", order.getAmountYuan().movePointRight(2).setScale(0, BigDecimal.ROUND_HALF_UP).longValueExact(),
            "currency", "CNY"));
        return body;
    }

    private static Map<String, Object> sceneInfo(String clientIp) {
        Map<String, Object> scene = new HashMap<>();
        scene.put("payer_client_ip", clientIp == null || clientIp.isBlank() ? "127.0.0.1" : clientIp);
        return scene;
    }

    private static java.time.Instant expireAt(VhOrder order) {
        Date created = order.getCreateTime() == null ? new Date() : order.getCreateTime();
        return created.toInstant().plus(ORDER_TTL);
    }

    /* ===== HTTP 与签名 ===== */

    private JsonNode postJson(String path, Map<String, Object> body, String orderNo) {
        try {
            String json = JSON.writeValueAsString(body);
            JsonNode resp = execute("POST", path, json, orderNo);
            return resp == null ? JSON.createObjectNode() : resp;
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("微信支付请求失败: path={} orderNo={} msg={}", path, orderNo, ex.getMessage());
            throw new BizException(502, "支付渠道暂时不可用，请稍后重试");
        }
    }

    private JsonNode getJson(String path, String orderNo) throws Exception {
        return execute("GET", path, "", orderNo);
    }

    /**
     * 带签名请求 + 应答验签。返回解析后的 JSON；非 2XX 抛 BizException（带官方错误码）。
     */
    private JsonNode execute(String method, String pathWithQuery, String body, String orderNo)
        throws Exception {
        Map<String, String> params = payChannelService.paramsOf("wechat");
        String mchId = params.get("mch_id");
        String serialNo = params.get("serial_no");
        PrivateKey privateKey = parsePrivateKey(params.get("private_key"));
        PublicKey publicKey = parsePublicKey(params.get("public_key"));

        String timestamp = String.valueOf(java.time.Instant.now().getEpochSecond());
        String nonce = nonce();
        String message = method + "\n" + pathWithQuery + "\n" + timestamp + "\n" + nonce + "\n"
            + body + "\n";
        String signature = sign(privateKey, message);
        String authorization = AUTH_PREFIX + " mchid=\"" + mchId + "\",nonce_str=\"" + nonce
            + "\",signature=\"" + signature + "\",timestamp=\"" + timestamp
            + "\",serial_no=\"" + serialNo + "\"";

        HttpRequest.Builder builder = HttpRequest.newBuilder()
            .uri(URI.create(HOST + pathWithQuery))
            .timeout(Duration.ofSeconds(15))
            .header("Authorization", authorization)
            .header("Accept", "application/json")
            .header("Content-Type", "application/json");
        if ("POST".equals(method)) {
            builder.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        } else {
            builder.GET();
        }

        HttpResponse<String> response =
            http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        String respBody = response.body() == null ? "" : response.body();

        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            String code = "";
            try {
                code = JSON.readTree(respBody).path("code").asText();
            } catch (Exception ignored) {
                // 报文不是 JSON：只记状态码
            }
            log.error("微信支付接口返回错误: path={} orderNo={} http={} code={}",
                pathWithQuery, orderNo, response.statusCode(), code);
            throw new BizException(502, "支付渠道暂时不可用，请稍后重试");
        }

        // 应答验签：微信支付公钥模式应答头 Wechatpay-Serial 必须是配置的公钥 ID
        String respSerial = header(response, "Wechatpay-Serial");
        String respTimestamp = header(response, "Wechatpay-Timestamp");
        String respNonce = header(response, "Wechatpay-Nonce");
        String respSignature = header(response, "Wechatpay-Signature");
        if (respTimestamp != null && respNonce != null && respSignature != null) {
            if (!params.get("public_key_id").equals(respSerial)
                || !verify(publicKey, respTimestamp + "\n" + respNonce + "\n" + respBody + "\n",
                    respSignature)) {
                log.error("微信应答验签失败: path={} orderNo={}", pathWithQuery, orderNo);
                // 探测流量/中间人：丢弃应答，宁可让上层重试也不能信
                throw new BizException(502, "支付渠道暂时不可用，请稍后重试");
            }
        }
        return respBody.isBlank() ? JSON.createObjectNode() : JSON.readTree(respBody);
    }

    private static String header(HttpResponse<String> response, String name) {
        return response.headers().firstValue(name).orElse(null);
    }

    private static String nonce() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static String sign(PrivateKey privateKey, String message) throws Exception {
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(privateKey);
        signer.update(message.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(signer.sign());
    }

    private static boolean verify(PublicKey publicKey, String message, String base64Signature)
        throws Exception {
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(publicKey);
        verifier.update(message.getBytes(StandardCharsets.UTF_8));
        return verifier.verify(Base64.getDecoder().decode(base64Signature));
    }

    /* ===== 密钥解析与解密 ===== */

    /**
     * 商户 API 证书私钥：apiclient_key.pem 是 PKCS#8 PEM，后台粘贴原文件内容即可。
     * 也兼容 PKCS#1（BEGIN RSA PRIVATE KEY）：手工补一层 PKCS#8 头再解析，省得运维卡格式。
     */
    static PrivateKey parsePrivateKey(String pem) {
        try {
            String body = pem.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
            byte[] der = Base64.getMimeDecoder().decode(body);
            if (pem.contains("BEGIN RSA PRIVATE KEY")) {
                der = pkcs1ToPkcs8(der);
            }
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (Exception ex) {
            throw new BizException("商户私钥格式不正确，请粘贴 apiclient_key.pem 的完整内容");
        }
    }

    /**
     * PKCS#1 RSAPrivateKey DER 外面包一层 PKCS#8 的 PrivateKeyInfo：
     * SEQUENCE { INTEGER 0, SEQUENCE{OID rsaEncryption, NULL}, OCTET STRING(原 DER) }
     */
    private static byte[] pkcs1ToPkcs8(byte[] pkcs1) {
        byte[] version = {0x02, 0x01, 0x00};
        byte[] alg = {0x30, 0x0d, 0x06, 0x09, 0x2a, (byte) 0x86, 0x48, (byte) 0x86,
            (byte) 0xf7, 0x0d, 0x01, 0x01, 0x01, 0x05, 0x00};
        byte[] octet = derWrap((byte) 0x04, pkcs1);
        byte[] algWrapped = derWrap((byte) 0x30, concat(version, concat(alg, octet)));
        return algWrapped;
    }

    private static byte[] derWrap(byte tag, byte[] content) {
        byte[] length = derLength(content.length);
        return concat(new byte[] {tag}, concat(length, content));
    }

    private static byte[] derLength(int length) {
        if (length < 0x80) {
            return new byte[] {(byte) length};
        }
        int count = 0;
        for (int v = length; v > 0; v >>= 8) {
            count++;
        }
        byte[] result = new byte[count + 1];
        result[0] = (byte) (0x80 | count);
        for (int i = count - 1; i >= 0; i--) {
            result[count - i] = (byte) (length >> (i * 8));
        }
        return result;
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] result = new byte[a.length + b.length];
        System.arraycopy(a, 0, result, 0, a.length);
        System.arraycopy(b, 0, result, a.length, b.length);
        return result;
    }

    /** 微信支付公钥：商户平台下载的 wxp_pub.pem，SubjectPublicKeyInfo（X.509）格式 */
    static PublicKey parsePublicKey(String pem) {
        try {
            byte[] der = Base64.getMimeDecoder()
                .decode(pem.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", ""));
            return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
        } catch (Exception ex) {
            throw new BizException("微信支付公钥格式不正确，请粘贴公钥文件的完整内容");
        }
    }

    /** 回调报文解密：APIv3 密钥（32 字节）做 AEAD_AES_256_GCM，官方示例实现 */
    static String aesGcmDecrypt(String apiV3Key, String associatedData, String nonce,
                                String ciphertext) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        SecretKeySpec key = new SecretKeySpec(apiV3Key.getBytes(StandardCharsets.UTF_8), "AES");
        GCMParameterSpec spec = new GCMParameterSpec(128, nonce.getBytes(StandardCharsets.UTF_8));
        cipher.init(Cipher.DECRYPT_MODE, key, spec);
        cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
        return new String(cipher.doFinal(Base64.getDecoder().decode(ciphertext)),
            StandardCharsets.UTF_8);
    }
}
