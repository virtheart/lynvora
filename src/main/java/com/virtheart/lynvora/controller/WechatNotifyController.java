package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaIgnore;
import com.virtheart.lynvora.service.OrderService;
import com.virtheart.lynvora.service.WechatPayService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 微信支付异步通知。
 *
 * <p>官方要求（支付成功回调通知）：验签通过回 200/204 且无应答包体；验签失败或业务处理失败
 * 回 4xx/5xx 并带 {@code {"code":"FAIL","message":"..."}}，微信会按衰减节奏重试。
 * 业务逻辑应在应答之后异步处理——这里发货是幂等闸门，同步做也不会超过应答时限。
 */
@Slf4j
@RestController
@RequestMapping("/pay/wechat")
@RequiredArgsConstructor
public class WechatNotifyController {

    private final OrderService orderService;
    private final WechatPayService wechatPayService;

    @SaIgnore
    @PostMapping("/notify")
    public ResponseEntity<Map<String, String>> notify(HttpServletRequest request,
                                                      @RequestBody String body) {
        Map<String, String> headers = new HashMap<>();
        for (String name : new String[] {"Wechatpay-Timestamp", "Wechatpay-Nonce",
            "Wechatpay-Signature", "Wechatpay-Serial"}) {
            headers.put(name, request.getHeader(name));
        }

        WechatPayService.NotifyResult result = wechatPayService.verifyNotify(headers, body);
        if (result == null || !result.signatureValid()) {
            // 验签失败：回 failure 等微信带正确签名重发；绝不回 success 放过伪造通知
            log.warn("微信回调验签未通过，拒绝");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("code", "FAIL", "message", "签名验证失败"));
        }
        if (!result.paymentSuccess()) {
            // 非支付成功事件（或探测流量）：验签已过，按官方要求应答成功即可，不做业务
            return ResponseEntity.ok().build();
        }

        boolean handled = orderService.handleWechatNotify(result.transaction());
        if (!handled) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("code", "FAIL", "message", "订单处理失败"));
        }
        return ResponseEntity.ok().build();
    }
}
