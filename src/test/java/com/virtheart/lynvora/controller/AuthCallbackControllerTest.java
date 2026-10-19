package com.virtheart.lynvora.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.service.AlipayLoginService;
import com.virtheart.lynvora.service.AuthIdentityService;
import com.virtheart.lynvora.service.AuthPendingService;
import com.virtheart.lynvora.service.AuthService;
import com.virtheart.lynvora.service.ConfigService;
import com.virtheart.lynvora.service.EmailLoginService;
import com.virtheart.lynvora.service.ExternalLoginService;
import com.virtheart.lynvora.service.PhoneLoginService;
import com.virtheart.lynvora.service.SmsService;
import com.virtheart.lynvora.service.VhUserService;
import com.virtheart.lynvora.service.WechatLoginService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * 授权回调的路由行为。锁两件事：
 * 1. 支付宝回跳的参数名是 auth_code（下划线）——曾经按驼峰 authCode 读，
 *    授权码明明带回来了却报「没有带回授权码」，线上支付宝登录从来没通过；
 * 2. 回调失败也 302 回登录页带原因，不再把一段 JSON 糊在用户脸上。
 */
class AuthCallbackControllerTest {

    private AlipayLoginService alipayLoginService;

    private WechatLoginService wechatLoginService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        alipayLoginService = mock(AlipayLoginService.class);
        wechatLoginService = mock(WechatLoginService.class);
        AuthController controller = new AuthController(
            mock(AuthService.class),
            wechatLoginService,
            mock(ExternalLoginService.class),
            mock(AuthPendingService.class),
            alipayLoginService,
            mock(EmailLoginService.class),
            mock(AuthIdentityService.class),
            mock(PhoneLoginService.class),
            mock(SmsService.class),
            mock(ConfigService.class),
            mock(VhUserService.class));
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    @DisplayName("支付宝回跳：认 auth_code（下划线），成功 302 到 service 给的地址")
    void alipayCallbackBindsAuthCode() throws Exception {
        when(alipayLoginService.handleCallback("code-123", "state-456"))
            .thenReturn("/chat?ticket=t-1");

        mockMvc.perform(get("/auth/alipay/callback")
                .param("auth_code", "code-123")
                .param("state", "state-456"))
            .andExpect(status().isFound())
            .andExpect(header().string("Location", "/chat?ticket=t-1"));
    }

    @Test
    @DisplayName("支付宝回调失败：302 回登录页，原因 URL 编码后跟在 loginError 上")
    void alipayCallbackFailureRedirectsWithReason() throws Exception {
        when(alipayLoginService.handleCallback(any(), any()))
            .thenThrow(new BizException(401, "支付宝没有带回授权码"));

        mockMvc.perform(get("/auth/alipay/callback")
                .param("auth_code", "code-123")
                .param("state", "state-456"))
            .andExpect(status().isFound())
            .andExpect(header().string("Location",
                "/login?loginError=" + java.net.URLEncoder.encode(
                    "支付宝没有带回授权码", java.nio.charset.StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("微信回调同样收编：失败也 302 回登录页")
    void wechatCallbackFailureRedirectsWithReason() throws Exception {
        when(wechatLoginService.authorizeCallback(anyString(), anyString()))
            .thenThrow(new BizException(401, "微信没有带回授权码"));

        mockMvc.perform(get("/auth/wechat/callback")
                .param("code", "wx-code")
                .param("state", "state-456"))
            .andExpect(status().isFound())
            .andExpect(header().string("Location",
                "/login?loginError=" + java.net.URLEncoder.encode(
                    "微信没有带回授权码", java.nio.charset.StandardCharsets.UTF_8)));
    }
}
