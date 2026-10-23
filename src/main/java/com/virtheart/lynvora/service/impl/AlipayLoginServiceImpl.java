package com.virtheart.lynvora.service.impl;

import com.alipay.api.AlipayApiException;
import com.alipay.api.AlipayClient;
import com.alipay.api.AlipayConfig;
import com.alipay.api.DefaultAlipayClient;
import com.alipay.api.request.AlipaySystemOauthTokenRequest;
import com.alipay.api.request.AlipayUserInfoShareRequest;
import com.alipay.api.response.AlipaySystemOauthTokenResponse;
import com.alipay.api.response.AlipayUserInfoShareResponse;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.entity.VhUser;
import com.virtheart.lynvora.service.AlipayLoginService;
import com.virtheart.lynvora.service.AuthPendingService;
import com.virtheart.lynvora.service.ExternalLoginService;
import com.virtheart.lynvora.service.VhPayChannelService;
import com.virtheart.lynvora.service.VhRoleService;
import com.virtheart.lynvora.service.VhUserService;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * 支付宝扫码登录实现。凭据按请求现读 vh_pay_channel，后台改配置即时生效。
 *
 * <p>state 与微信同款约定：值就是回跳路径，GETDEL 判一次性；回跳地址只认站内路径，
 * 防开放重定向。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AlipayLoginServiceImpl implements AlipayLoginService {

    private static final String STATE_KEY = "lynvora:alipay:state:";

    private static final int STATE_TTL_SECONDS = 600;

    private static final String DEFAULT_RETURN_TO = "/chat";

    private final VhPayChannelService payChannelService;
    private final ExternalLoginService externalLoginService;
    private final VhRoleService roleService;
    private final VhUserService userService;
    private final AuthPendingService authPendingService;
    private final StringRedisTemplate redisTemplate;

    @Override
    public boolean available() {
        Map<String, String> params = payChannelService.paramsOf("alipay");
        return notBlank(params.get("app_id")) && notBlank(params.get("private_key"))
            && notBlank(params.get("alipay_public_key")) && notBlank(params.get("login_redirect_uri"));
    }

    @Override
    public String authorizeUrl(String returnTo) {
        requireAvailable();
        String state = UUID.randomUUID().toString().replace("-", "");
        redisTemplate.opsForValue()
            .set(STATE_KEY + state, safeReturnTo(returnTo), Duration.ofSeconds(STATE_TTL_SECONDS));
        Map<String, String> params = payChannelService.paramsOf("alipay");
        // 官方规则：授权页与 OpenAPI 网关是两个域名。沙箱用 openauth-sandbox.dl.alipaydev.com，
        // 线上用 openauth.alipay.com；scope=auth_user（官方 scope 取值），可拿 user_id 与用户信息
        String authorizePage = isSandbox(params.get("gateway"))
            ? "https://openauth-sandbox.dl.alipaydev.com/oauth2/publicAppAuthorize.htm"
            : "https://openauth.alipay.com/oauth2/publicAppAuthorize.htm";
        return UriComponentsBuilder.fromUriString(authorizePage)
            .queryParam("app_id", params.get("app_id"))
            .queryParam("scope", "auth_user")
            .queryParam("redirect_uri", params.get("login_redirect_uri"))
            .queryParam("state", state)
            .build().toUriString();
    }

    /** 沙箱网关特征：openapi-sandbox.dl.alipaydev.com（官方沙箱接入指南的域名） */
    private static boolean isSandbox(String gateway) {
        return gateway != null && (gateway.contains("sandbox") || gateway.contains("alipaydev"));
    }

    @Override
    public String handleCallback(String authCode, String state) {
        requireAvailable();
        if (authCode == null || authCode.isBlank()) {
            throw new BizException(401, "支付宝没有带回授权码");
        }
        String returnTo = state == null ? null : redisTemplate.opsForValue().getAndDelete(STATE_KEY + state);
        if (returnTo == null) {
            throw new BizException(401, "授权已过期，请重新登录");
        }

        Map<String, String> params = payChannelService.paramsOf("alipay");
        String userId;
        String nickname = null;
        String avatar = null;
        try {
            AlipayClient client = clientOf(params);
            AlipaySystemOauthTokenRequest tokenRequest = new AlipaySystemOauthTokenRequest();
            tokenRequest.setGrantType("authorization_code");
            tokenRequest.setCode(authCode);
            AlipaySystemOauthTokenResponse tokenResponse = client.execute(tokenRequest);
            if (!tokenResponse.isSuccess() || tokenResponse.getUserId() == null) {
                // SDK 的 isSuccess() 只查 subCode：响应节点解析成功但字段全缺（code/msg/subCode
                // 全 null）时它判真，光记 code/msg 等于什么都没记。把响应体一起打出来
                // （token 类字段脱敏）——空壳响应多半是应用侧没开通「获取会员信息」
                // 或授权回调地址与开放平台配置不一致，没有报文只能靠猜。
                boolean emptyShell = tokenResponse.getCode() == null
                    && tokenResponse.getMsg() == null
                    && tokenResponse.getSubCode() == null;
                log.warn("支付宝换 token 失败: code={} msg={} subCode={} emptyShell={} body={}",
                    tokenResponse.getCode(), tokenResponse.getMsg(), tokenResponse.getSubCode(),
                    emptyShell, maskTokenBody(tokenResponse.getBody()));
                throw new BizException(401,
                    emptyShell
                        ? "支付宝未返回用户信息，请稍后重试或联系管理员"
                        : "支付宝登录失败，请重试");
            }
            userId = tokenResponse.getUserId();

            // 昵称头像尽力拿：接口没签约或报错都不挡登录
            try {
                AlipayUserInfoShareResponse info = client.execute(new AlipayUserInfoShareRequest(),
                    tokenResponse.getAccessToken());
                if (info.isSuccess()) {
                    nickname = info.getNickName();
                    avatar = info.getAvatar();
                }
            } catch (AlipayApiException ignored) {
                // 拿不到用户信息只影响昵称头像
            }
        } catch (AlipayApiException ex) {
            log.error("支付宝登录异常: {}", ex.getErrMsg(), ex);
            throw new BizException(401, "支付宝登录失败，请重试");
        } catch (BizException ex) {
            // 里面显式抛的业务异常原样透传，别被下面的兜底改成语义
            throw ex;
        } catch (RuntimeException ex) {
            // SDK 把签名/网络异常包成 RuntimeException 抛出来（私钥格式不对、连不上网关
            // 都会走这条）：不接住就是 500 + 一段 JSON 糊在用户脸上。统一翻成可读的业务异常，
            // 由控制器 302 回登录页展示。
            log.error("支付宝登录调用异常: {}", ex.getMessage(), ex);
            throw new BizException(401, "支付宝登录失败，请重试");
        }

        VhUser existing = externalLoginService.findByIdentity(AuthPendingService.PROVIDER_ALIPAY, userId);
        if (existing != null) {
            ensureBaselineRole(existing.getId());
            String ticket = externalLoginService.issueLoginTicket(existing.getId());
            return UriComponentsBuilder.fromUriString(returnTo)
                .queryParam("ticket", ticket).build().toUriString();
        }
        String pending = authPendingService.putIdentity(
            new AuthPendingService.Identity(AuthPendingService.PROVIDER_ALIPAY, userId, nickname, avatar));
        return UriComponentsBuilder.fromUriString(returnTo)
            .queryParam("pending_ticket", pending).build().toUriString();
    }

    private AlipayClient clientOf(Map<String, String> params) throws AlipayApiException {
        AlipayConfig config = new AlipayConfig();
        config.setServerUrl(params.get("gateway"));
        config.setAppId(params.get("app_id"));
        config.setPrivateKey(params.get("private_key"));
        config.setAlipayPublicKey(params.get("alipay_public_key"));
        config.setFormat("json");
        config.setCharset("UTF-8");
        config.setSignType("RSA2");
        return new DefaultAlipayClient(config);
    }

    /**
     * 账号至少挂一个基础角色：与微信登录同款兜底，把早期建的老账号一起补齐。
     */
    private void ensureBaselineRole(Long userId) {
        if (!roleService.listEnabledRoleCodes(userId).isEmpty()) {
            return;
        }
        try {
            userService.grantRoleByCode(userId, BuiltInRole.USER_CODE);
        } catch (Exception ex) {
            log.warn("支付宝登录补默认角色失败: userId={} cause={}", userId, ex.getMessage());
        }
    }

    /**
     * 响应体脱敏后再进日志：排查「空壳响应」要看结构，但 access_token /
     * refresh_token 这类凭据不能落到日志里。超长截断，防止把整个报文刷爆。
     */
    static String maskTokenBody(String body) {
        if (body == null || body.isBlank()) {
            return "(empty)";
        }
        String masked = body.replaceAll(
            "\"(access_token|refresh_token|user_id|open_id)\"\\s*:\\s*\"[^\"]*\"",
            "\"$1\":\"***\"");
        return masked.length() > 500 ? masked.substring(0, 500) + "…" : masked;
    }

    private void requireAvailable() {
        if (!available()) {
            throw new BizException("未配置支付宝登录，请在后台支付配置里补齐应用凭据与登录回调地址");
        }
    }

    private static String safeReturnTo(String returnTo) {
        if (returnTo == null || returnTo.isBlank()) {
            return DEFAULT_RETURN_TO;
        }
        if (!returnTo.startsWith("/") || returnTo.startsWith("//") || returnTo.startsWith("/\\")) {
            return DEFAULT_RETURN_TO;
        }
        int hash = returnTo.indexOf('#');
        if (hash >= 0) {
            returnTo = returnTo.substring(0, hash);
        }
        return returnTo.isBlank() ? DEFAULT_RETURN_TO : returnTo;
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
