package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaIgnore;
import com.virtheart.lynvora.service.OrderService;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import jakarta.servlet.http.HttpServletRequest;

/**
 * 支付宝异步通知。
 *
 * <p>三个硬性要求（少一个就白接）：
 * <ul>
 *   <li>响应体是纯文本 {@code success}——不是 JSON 信封。回别的格式渠道会认为通知失败并重试</li>
 *   <li>验签在一切之前：不验签的通知等于谁都能伪造「已付款」</li>
 *   <li>本端点不重定向：notify_url 一跳就不算收到，success 也送不回去</li>
 * </ul>
 */
@Slf4j
@RestController
@RequestMapping("/pay/alipay")
@RequiredArgsConstructor
public class AlipayNotifyController {

    private final OrderService orderService;

    @SaIgnore
    @PostMapping("/notify")
    public String notify(HttpServletRequest request) {
        Map<String, String> params = new HashMap<>();
        Enumeration<String> names = request.getParameterNames();
        while (names.hasMoreElements()) {
            String name = names.nextElement();
            params.put(name, request.getParameter(name));
        }
        if (params.isEmpty()) {
            return "failure";
        }

        boolean accepted = orderService.handleAlipayNotify(params);
        // 只回 success / failure 两个词：渠道按这两个字判断，多一个字符都算失败
        return accepted ? "success" : "failure";
    }
}
