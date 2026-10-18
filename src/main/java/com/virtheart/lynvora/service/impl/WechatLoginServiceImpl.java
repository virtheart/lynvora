package com.virtheart.lynvora.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.virtheart.lynvora.core.config.WechatProperties;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.wechat.WechatApi;
import com.virtheart.lynvora.entity.VhUser;
import com.virtheart.lynvora.entity.vo.LoginVO;
import com.virtheart.lynvora.entity.vo.UserVO;
import com.virtheart.lynvora.entity.vo.WechatQrVO;
import com.virtheart.lynvora.service.AuthPendingService;
import com.virtheart.lynvora.service.ExternalLoginService;
import com.virtheart.lynvora.service.VhFileService;
import com.virtheart.lynvora.service.VhRoleService;
import com.virtheart.lynvora.service.VhUserService;
import com.virtheart.lynvora.service.WechatLoginService;
import java.time.Duration;
import java.util.Date;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * 微信开放平台只有 HTTP 接口、没有官方 Java SDK，所以按文档声明了一个 HTTP Interface（{@link WechatApi}）。
 *
 * <p>账号只认 {@code unionid}：同一个人从网站应用还是小程序进来，openid 是两个值，unionid 才是同一个主体下
 * 那个不变的标识，所以库里只存它。access_token 与 openid 用完即弃，一期不调需要它们的接口，
 * 把会过期的凭据留在库里只是多一份要刷新的东西。
 *
 * <p>回调落地不设中间页：微信 302 直接送回用户原来在看的那一页，地址上带一张一次性 ticket，
 * 前端就地换成 token（见 lynvora-ui 的 claimTicketHandoff）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WechatLoginServiceImpl implements WechatLoginService {

    /** 网站应用只有这一个 scope；snsapi_base 那档拿不到用户信息 */
    private static final String SCOPE = "snsapi_login";

    /** 扫码登录只可能发生在浏览器里 */
    private static final String DEVICE_TYPE = "web";

    private static final String STATE_KEY = "lynvora:wechat:state:";

    private static final String TICKET_KEY = "lynvora:auth:login-ticket:";

    /** state 时效：微信侧 code 十分钟，这里取齐 */
    private static final int STATE_TTL_SECONDS = 600;

    /** ticket 时效：它只用来把 token 从服务端送进浏览器，读完即失效，一分钟足够 */
    private static final int TICKET_TTL_SECONDS = 60;

    /** 没带回跳路径时扫码成功后的落点 */
    private static final String DEFAULT_RETURN_TO = "/chat";

    private final WechatProperties wechatProperties;
    private final WechatApi wechatApi;
    private final VhUserService vhUserService;
    private final VhRoleService vhRoleService;
    private final VhFileService vhFileService;
    private final StringRedisTemplate redisTemplate;
    private final ExternalLoginService externalLoginService;
    private final AuthPendingService authPendingService;

    @Override
    public WechatQrVO qrCode(String returnTo) {
        requireConfigured();
        String state = randomKey();
        // state 的值就是回跳路径：回调时取出来，拼在 ticket 前面，前端因此不需要中间页
        redisTemplate.opsForValue()
            .set(STATE_KEY + state, safeReturnTo(returnTo), Duration.ofSeconds(STATE_TTL_SECONDS));
        return new WechatQrVO(wechatProperties.getAppid(), SCOPE, wechatProperties.getRedirectUri(), state,
            STATE_TTL_SECONDS);
    }

    /**
     * state 用 Redis 的 GETDEL 判一次性：读走即删，说明这张 state 确实是本服务签出且没用过的，
     * 删掉的值就是签出时存下的回跳路径。
     */
    @Override
    public String authorizeCallback(String code, String state) {
        requireConfigured();
        if (code == null || code.isBlank()) {
            throw new BizException(401, "微信没有带回授权码");
        }
        String returnTo = state == null ? null : redisTemplate.opsForValue().getAndDelete(STATE_KEY + state);
        if (returnTo == null) {
            throw new BizException(401, "扫码已过期，请重新扫码");
        }

        WechatApi.AccessToken token = wechatApi.accessToken(wechatProperties.getAppid(),
            wechatProperties.getSecret(), code, "authorization_code");
        if (token.errCode() != null && token.errCode() != 0) {
            log.warn("微信换取 access_token 失败: errcode={} errmsg={}", token.errCode(), token.errorMessage());
            throw new BizException(401, "微信扫码登录失败，请重新扫码");
        }
        String unionId = token.unionId();
        if (unionId == null || unionId.isBlank()) {
            log.warn("微信未返回 unionid: scope={} openid={}", token.scope(), masked(token.openId()));
            throw new BizException(401, "未取得微信 unionid，请检查开放平台应用配置");
        }

        // 认得出 → 登录票据；认不出 → 待定票据（前端让用户选绑定现有账号或注册新账号）
        return resolveIdentity(unionId, token, returnTo);
    }

    @Override
    public LoginVO loginByTicket(String ticket) {
        String userId = ticket == null ? null : redisTemplate.opsForValue().getAndDelete(TICKET_KEY + ticket);
        if (userId == null) {
            throw new BizException(401, "登录票据已失效，请重新扫码");
        }
        VhUser user = vhUserService.getById(Long.valueOf(userId));
        if (user == null) {
            throw BizException.notFound("账号不存在");
        }
        StpUtil.login(user.getId(), DEVICE_TYPE);
        // 与账号密码登录保持一致：每次登录都刷新最近登录时间
        VhUser touch = new VhUser();
        touch.setId(user.getId());
        touch.setLastLoginTime(new Date());
        vhUserService.updateById(touch);
        // 头像出参换成带签名链接，1 天：与账号密码登录那条路保持一致
        return new LoginVO(StpUtil.getTokenValue(),
            UserVO.of(user, vhRoleService.listEnabledRoleCodes(user.getId()),
                vhFileService.renderUrl(user.getAvatar(), 1)));
    }

    /**
     * 认 unionid：认得出直接发票登录；认不出不再静默建号——
     * 身份暂存成待定票据交前端，由用户选「绑定现有账号」或「注册新账号」。
     */
    private String resolveIdentity(String unionId, WechatApi.AccessToken token, String returnTo) {
        VhUser existing = externalLoginService.findByIdentity(AuthPendingService.PROVIDER_WECHAT, unionId);
        if (existing != null) {
            ensureBaselineRole(existing.getId());
            String ticket = externalLoginService.issueLoginTicket(existing.getId());
            return UriComponentsBuilder.fromUriString(returnTo)
                .queryParam("ticket", ticket).build().toUriString();
        }
        // 认不出：拉一下资料（昵称头像），随待定票据一起暂存，注册/绑定时用
        WechatApi.UserProfile profile = fetchProfile(token);
        AuthPendingService.Identity identity = new AuthPendingService.Identity(
            AuthPendingService.PROVIDER_WECHAT, unionId,
            profile == null ? null : profile.nickname(),
            profile == null ? null : profile.avatarUrl());
        String pending = authPendingService.putIdentity(identity);
        return UriComponentsBuilder.fromUriString(returnTo)
            .queryParam("pending_ticket", pending).build().toUriString();
    }

    /** 拉微信用户信息；拿不到只记日志返回 null，登录不依赖它 */
    private WechatApi.UserProfile fetchProfile(WechatApi.AccessToken token) {
        if (token.accessToken() == null || token.openId() == null) {
            return null;
        }
        try {
            WechatApi.UserProfile profile = wechatApi.userProfile(token.accessToken(), token.openId(), "zh_CN");
            if (profile.errCode() != null && profile.errCode() != 0) {
                log.warn("微信取用户信息失败: errcode={}", profile.errCode());
                return null;
            }
            return profile;
        } catch (Exception ex) {
            log.warn("微信取用户信息异常: {}", ex.getMessage());
            return null;
        }
    }

    /**
     * 账号至少挂一个基础角色。
     *
     * <p>扫码进来的就是普通用户；一个角色都没有的账号，任何按角色判断的功能都绕开它，
     * 后台的角色列也显示为空，事后只能手工补。已有任意启用角色就不动——管理员扫码登录
     * 不该被再塞一个 user。
     *
     * <p>登录时兜一次而不是只在注册时给，是为了把早期建的老账号一起补齐。
     */
    private void ensureBaselineRole(Long userId) {
        if (!vhRoleService.listEnabledRoleCodes(userId).isEmpty()) {
            return;
        }
        try {
            vhUserService.grantRoleByCode(userId, BuiltInRole.USER_CODE);
            log.info("微信登录补默认角色: userId={} role={}", userId, BuiltInRole.USER_CODE);
        } catch (Exception ex) {
            // 角色表异常不该把登录挡在门外，缺角色是部署问题，不是登录失败的理由
            log.warn("微信登录补默认角色失败: userId={} cause={}", userId, ex.getMessage());
        }
    }

    /**
     * 回跳路径只认站内路径：协议相对地址（{@code //host}、{@code /\host}）会被浏览器解析成
     * 外部站点，等于开放重定向；fragment 会吃掉后面的 ticket 参数，一并去掉。
     */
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

    private void requireConfigured() {
        if (!wechatProperties.configured()) {
            throw new BizException("未配置微信登录，请补齐 WECHAT_APPID / WECHAT_SECRET / WECHAT_REDIRECT_URI");
        }
    }

    /**
     * 日志用的打码：unionid / openid 能定位到真人，整串落盘等于把标识符抄进了日志系统。
     *
     * <p>留前 4 后 2 位是为了能把同一个人的多行日志串起来，不足以还原原值。
     */
    private static String masked(String value) {
        if (value == null || value.length() <= 6) {
            return "***";
        }
        return value.substring(0, 4) + "***" + value.substring(value.length() - 2);
    }

    private static String randomKey() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
