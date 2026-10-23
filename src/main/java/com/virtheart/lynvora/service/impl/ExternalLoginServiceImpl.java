package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.entity.VhUser;
import com.virtheart.lynvora.service.AuthPendingService;
import com.virtheart.lynvora.service.AuthPendingService.Identity;
import com.virtheart.lynvora.service.ExternalLoginService;
import com.virtheart.lynvora.service.MembershipService;
import com.virtheart.lynvora.service.PartnerService;
import com.virtheart.lynvora.service.VhFileService;
import com.virtheart.lynvora.service.VhRoleService;
import com.virtheart.lynvora.service.VhUserService;
import java.time.Duration;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

/**
 * 外部身份认领的统一实现。微信与支付宝共用这一套：
 * 认人按渠道列（wx_unionid / alipay_user_id），绑定/注册走同一套冲突检查。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExternalLoginServiceImpl implements ExternalLoginService {

    private static final String TICKET_KEY = "lynvora:auth:login-ticket:";

    /** 登录票据时效：它只负责把用户 ID 从回调安全送到前端，一分钟足够 */
    private static final Duration TICKET_TTL = Duration.ofSeconds(60);

    /** 头像字节上限：微信头像只有几十 KB，2MB 足够兜住异常响应 */
    private static final int MAX_AVATAR_BYTES = 2 * 1024 * 1024;

    /** 微信头像 Content-Type → 扩展名白名单，与 VhFileServiceImpl 的场景约定一致 */
    private static final Map<String, String> AVATAR_EXTENSION = Map.of(
        "image/jpeg", "jpg", "image/png", "png", "image/gif", "gif", "image/webp", "webp");

    private final VhUserService userService;
    private final VhRoleService roleService;
    private final VhFileService fileService;
    private final PartnerService partnerService;
    private final MembershipService membershipService;
    private final StringRedisTemplate redisTemplate;
    private final RestClient.Builder restClientBuilder;

    private RestClient avatarClient;

    private RestClient avatarClient() {
        if (avatarClient == null) {
            avatarClient = restClientBuilder.build();
        }
        return avatarClient;
    }

    @Override
    public VhUser findByIdentity(String provider, String openId) {
        if (openId == null || openId.isBlank()) {
            return null;
        }
        return userService.getOne(Wrappers.<VhUser>lambdaQuery()
            .eq(AuthPendingService.PROVIDER_WECHAT.equals(provider)
                ? VhUser::getWxUnionid : VhUser::getAlipayUserId, openId), false);
    }

    @Override
    public String issueLoginTicket(Long userId) {
        String ticket = UUID.randomUUID().toString().replace("-", "");
        redisTemplate.opsForValue().set(TICKET_KEY + ticket, String.valueOf(userId), TICKET_TTL);
        return ticket;
    }

    @Override
    public com.virtheart.lynvora.entity.vo.LoginVO loginAs(Long userId) {
        cn.dev33.satoken.stp.StpUtil.login(userId, "web");
        VhUser patch = new VhUser();
        patch.setId(userId);
        patch.setLastLoginTime(new Date());
        userService.updateById(patch);
        VhUser user = userService.getById(userId);
        return new com.virtheart.lynvora.entity.vo.LoginVO(
            cn.dev33.satoken.stp.StpUtil.getTokenValue(),
            com.virtheart.lynvora.entity.vo.UserVO.of(user,
                roleService.listEnabledRoleCodes(userId),
                fileService.renderUrl(user.getAvatar(), 1)));
    }

    @Override
    @Transactional
    public void bindIdentity(Long userId, Identity identity) {
        VhUser user = userService.getById(userId);
        if (user == null) {
            throw BizException.notFound("账号不存在");
        }
        boolean wechat = AuthPendingService.PROVIDER_WECHAT.equals(identity.provider());
        String openId = identity.openId();

        // 身份已属于别的账号：先解绑才能过来
        VhUser holder = findByIdentity(identity.provider(), openId);
        if (holder != null && !holder.getId().equals(userId)) {
            throw new BizException(409, "该" + (wechat ? "微信" : "支付宝")
                + "已绑定其他账号，请先在原账号解绑");
        }
        // 账号这个渠道已经绑了别的身份：换绑必须先解绑
        String current = wechat ? user.getWxUnionid() : user.getAlipayUserId();
        if (current != null && !current.isBlank() && !current.equals(openId)) {
            throw new BizException(409, "该账号已绑定其他" + (wechat ? "微信" : "支付宝")
                + "，请先解绑再换绑");
        }
        if (openId.equals(current)) {
            return; // 绑的就是现在这个：幂等成功
        }
        try {
            userService.update(Wrappers.<VhUser>lambdaUpdate()
                .eq(VhUser::getId, userId)
                .set(wechat ? VhUser::getWxUnionid : VhUser::getAlipayUserId, openId));
        } catch (DuplicateKeyException ex) {
            // 并发绑同一身份，或软删账号占着唯一索引：库里唯一索引是最后一道闸
            log.warn("绑定{}身份撞唯一索引: userId={} provider={}",
                wechat ? "微信" : "支付宝", userId, identity.provider());
            throw new BizException(409, "该" + (wechat ? "微信" : "支付宝")
                + "已绑定其他账号（可能是已注销账号），请先解绑");
        }
        // 微信头像只在绑定那一刻转存一次；账号还没有头像时才补，避免覆盖用户自己上传的
        if (wechat && identity.avatarUrl() != null && (user.getAvatar() == null || user.getAvatar().isBlank()
            || user.getAvatar().startsWith("http"))) {
            String key = stashAvatar(identity.avatarUrl(), userId);
            if (key != null) {
                userService.update(Wrappers.<VhUser>lambdaUpdate()
                    .eq(VhUser::getId, userId)
                    .set(VhUser::getAvatar, key));
            }
        }
        log.info("绑定外部身份: userId={} provider={}", userId, identity.provider());
    }

    @Override
    @Transactional
    public VhUser registerWithIdentity(Identity identity, String email, String nickname,
                                       String inviteCode) {
        boolean wechat = AuthPendingService.PROVIDER_WECHAT.equals(identity.provider());
        VhUser user = new VhUser();
        if (wechat) {
            user.setWxUnionid(identity.openId());
        } else {
            user.setAlipayUserId(identity.openId());
        }
        user.setEmail(email);
        user.setNickname(nickname != null && !nickname.isBlank() ? nickname
            : (wechat ? "微信用户" : "支付宝用户"));
        user.setStatus(1);
        try {
            userService.save(user);
        } catch (DuplicateKeyException ex) {
            // 身份被并发注册占住：查一次，查不到就是软删账号占坑，重试无意义
            VhUser raced = findByIdentity(identity.provider(), identity.openId());
            if (raced == null) {
                throw new BizException(409, "该" + (wechat ? "微信" : "支付宝")
                    + "已绑定其他账号（可能是已注销账号），请先解绑");
            }
            return raced;
        }
        if (wechat && identity.avatarUrl() != null) {
            String key = stashAvatar(identity.avatarUrl(), user.getId());
            if (key != null) {
                userService.update(Wrappers.<VhUser>lambdaUpdate()
                    .eq(VhUser::getId, user.getId())
                    .set(VhUser::getAvatar, key));
            }
        }
        grantBaselineRole(user.getId());
        // 赠送失败不能把注册挡住
        try {
            membershipService.grantRegistrationGift(user.getId());
        } catch (Exception ex) {
            log.warn("注册赠送会员失败: userId={} cause={}", user.getId(), ex.getMessage());
        }
        // 归因失败不能把注册挡住
        try {
            partnerService.bindInviter(user.getId(), inviteCode,
                "wechat".equals(identity.provider()) ? "miniprogram" : "web");
        } catch (Exception ex) {
            log.warn("推广归因失败: userId={} cause={}", user.getId(), ex.getMessage());
        }
        log.info("外部身份注册新账号: userId={} provider={} email={}",
            user.getId(), identity.provider(), email);
        return user;
    }

    private void grantBaselineRole(Long userId) {
        try {
            userService.grantRoleByCode(userId, BuiltInRole.USER_CODE);
        } catch (Exception ex) {
            log.warn("注册补默认角色失败: userId={} cause={}", userId, ex.getMessage());
        }
    }

    /** 微信头像下载后转存对象存储；失败只记日志，不挡注册/绑定 */
    private String stashAvatar(String avatarUrl, Long uploaderId) {
        if (avatarUrl == null || avatarUrl.isBlank()) {
            return null;
        }
        try {
            ResponseEntity<byte[]> response = avatarClient().get().uri(avatarUrl)
                .retrieve().toEntity(byte[].class);
            byte[] bytes = response.getBody();
            if (bytes == null || bytes.length == 0 || bytes.length > MAX_AVATAR_BYTES) {
                return null;
            }
            MediaType contentType = response.getHeaders().getContentType();
            String extension = contentType == null ? null : AVATAR_EXTENSION.get(
                contentType.getType().toLowerCase(Locale.ROOT) + "/"
                    + contentType.getSubtype().toLowerCase(Locale.ROOT));
            if (extension == null) {
                return null;
            }
            return fileService.uploadBytes(bytes, "avatar", extension, uploaderId);
        } catch (Exception ex) {
            log.warn("微信头像转存失败: {}", ex.getMessage());
            return null;
        }
    }
}
