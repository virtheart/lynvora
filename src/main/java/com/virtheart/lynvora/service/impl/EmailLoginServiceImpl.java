package com.virtheart.lynvora.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.entity.VhUser;
import com.virtheart.lynvora.entity.vo.LoginVO;
import com.virtheart.lynvora.entity.vo.UserVO;
import com.virtheart.lynvora.service.AuthPendingService;
import com.virtheart.lynvora.service.EmailLoginService;
import com.virtheart.lynvora.service.ExternalLoginService;
import com.virtheart.lynvora.service.MailService;
import com.virtheart.lynvora.service.MembershipService;
import com.virtheart.lynvora.service.PartnerService;
import com.virtheart.lynvora.service.VhFileService;
import com.virtheart.lynvora.service.VhRoleService;
import com.virtheart.lynvora.service.VhUserService;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Date;
import java.util.Map;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 邮箱验证码登录实现。
 *
 * <p>验证码存 Redis（10 分钟），同邮箱 60 秒一条、每天 20 条，连续错 5 次作废——
 * 防接口被当短信网关刷、防验证码爆破。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailLoginServiceImpl implements EmailLoginService {

    private static final Pattern EMAIL = Pattern.compile("^[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+$");
    private static final Pattern CODE = Pattern.compile("\\d{6}");

    private static final String CODE_KEY = "lynvora:auth:email-code:";
    private static final String CODE_FAIL_KEY = "lynvora:auth:email-code-fail:";
    private static final String SEND_INTERVAL_KEY = "lynvora:auth:email-send-gap:";
    private static final String SEND_DAILY_KEY = "lynvora:auth:email-send-day:";

    private static final Duration CODE_TTL = Duration.ofMinutes(10);
    private static final int CODE_TTL_MINUTES = 10;
    private static final int MAX_FAILS = 5;
    private static final int DAILY_LIMIT = 20;

    /** 邮箱验证码登录只发生在浏览器 */
    private static final String DEVICE_TYPE = "web";

    private final VhUserService userService;
    private final VhRoleService roleService;
    private final VhFileService fileService;
    private final MailService mailService;
    private final AuthPendingService authPendingService;
    private final PartnerService partnerService;
    private final MembershipService membershipService;
    private final StringRedisTemplate redisTemplate;
    private final SecureRandom random = new SecureRandom();

    @Override
    public void sendCode(String email) {
        String normalized = normalizeEmail(email);
        // 60 秒一条：验证码场景不需要连发，连发只会被拿去做邮件轰炸
        Boolean first = redisTemplate.opsForValue()
            .setIfAbsent(SEND_INTERVAL_KEY + normalized, "1", Duration.ofSeconds(60));
        if (!Boolean.TRUE.equals(first)) {
            throw new BizException("发送太频繁，请 1 分钟后再试");
        }
        String dayKey = SEND_DAILY_KEY + normalized + ":" + new java.text.SimpleDateFormat("yyyyMMdd")
            .format(new Date());
        Long count = redisTemplate.opsForValue().increment(dayKey);
        if (count != null && count == 1) {
            redisTemplate.expire(dayKey, Duration.ofDays(1));
        }
        if (count != null && count > DAILY_LIMIT) {
            throw new BizException("今天的验证码发送次数已达上限，请明天再试");
        }

        String code = String.format("%06d", random.nextInt(1_000_000));
        redisTemplate.opsForValue().set(CODE_KEY + normalized, code, CODE_TTL);
        redisTemplate.delete(CODE_FAIL_KEY + normalized);
        // 发信失败要抛出去：用户在等验证码，静默失败等于让人对着空邮箱干等
        mailService.send(normalized, "email_code", Map.of("code", code, "minutes", CODE_TTL_MINUTES));
        log.info("登录验证码已发送: email={}", masked(normalized));
    }

    @Override
    public LoginOutcome login(String email, String code) {
        String normalized = normalizeEmail(email);
        checkCode(normalized, code);

        VhUser user = userService.getOne(Wrappers.<VhUser>lambdaQuery()
            .eq(VhUser::getEmail, normalized), false);
        if (user != null) {
            if (!Integer.valueOf(1).equals(user.getStatus())) {
                throw new BizException(403, "账号已停用");
            }
            touch(user.getId());
            return new LoginOutcome(doLogin(user), null);
        }
        // 认不出：不建号，邮箱暂存成待定票据交前端选择
        String pendingTicket = authPendingService.putEmail(normalized);
        return new LoginOutcome(null, pendingTicket);
    }

    /** 验证码校验公共段：格式、存在性、失败次数、一次性作废 */
    private void checkCode(String normalized, String code) {
        if (code == null || !CODE.matcher(code.trim()).matches()) {
            throw new BizException("验证码格式不正确");
        }
        String stored = redisTemplate.opsForValue().get(CODE_KEY + normalized);
        if (stored == null) {
            throw new BizException("验证码已过期，请重新获取");
        }
        // 失败计数在验证码自身过期之上再卡一道：6 位码 + 5 次机会，爆破概率可以忽略
        Long fails = redisTemplate.opsForValue().increment(CODE_FAIL_KEY + normalized);
        if (fails != null && fails == 1) {
            redisTemplate.expire(CODE_FAIL_KEY + normalized, CODE_TTL);
        }
        if (fails != null && fails > MAX_FAILS) {
            redisTemplate.delete(CODE_KEY + normalized);
            throw new BizException("错误次数过多，验证码已作废，请重新获取");
        }
        if (!stored.equals(code.trim())) {
            throw new BizException("验证码不正确");
        }
        // 验证通过：码与失败计数一并作废，防重放
        redisTemplate.delete(CODE_KEY + normalized);
        redisTemplate.delete(CODE_FAIL_KEY + normalized);
    }

    @Override
    public String verifyOnly(String email, String code) {
        String normalized = normalizeEmail(email);
        checkCode(normalized, code);
        return authPendingService.putEmail(normalized);
    }

    @Override
    @Transactional
    public LoginVO register(String pendingTicket, String nickname, String inviteCode) {
        // 票据读走即删：注册是一次性动作，不能拿同一张票开两个号
        String email = authPendingService.takeEmail(pendingTicket);
        if (email == null) {
            throw new BizException("注册会话已过期，请重新验证邮箱");
        }
        VhUser holder = userService.getOne(Wrappers.<VhUser>lambdaQuery()
            .eq(VhUser::getEmail, email), false);
        if (holder != null) {
            // 邮箱被并发注册抢注或已存在：直接让人登录那个账号比报错友好
            touch(holder.getId());
            return doLogin(holder);
        }
        VhUser user = new VhUser();
        user.setEmail(email);
        user.setNickname(nickname == null || nickname.isBlank() ? "邮箱用户" : nickname.trim());
        user.setStatus(1);
        boolean created = true;
        try {
            userService.save(user);
        } catch (org.springframework.dao.DuplicateKeyException ex) {
            VhUser raced = userService.getOne(Wrappers.<VhUser>lambdaQuery()
                .eq(VhUser::getEmail, email), false);
            if (raced == null) {
                throw new BizException(409, "该邮箱已被其他账号使用（可能是已注销账号）");
            }
            user = raced;
            created = false;
        }
        if (created) {
            // 归因与赠送失败不能把注册挡住：异常只记日志
            try {
                partnerService.bindInviter(user.getId(), inviteCode, "web");
            } catch (Exception ex) {
                log.warn("推广归因失败: userId={} cause={}", user.getId(), ex.getMessage());
            }
            try {
                membershipService.grantRegistrationGift(user.getId());
            } catch (Exception ex) {
                log.warn("注册赠送会员失败: userId={} cause={}", user.getId(), ex.getMessage());
            }
        }
        try {
            userService.grantRoleByCode(user.getId(), com.virtheart.lynvora.core.security.BuiltInRole.USER_CODE);
        } catch (Exception ex) {
            log.warn("注册补默认角色失败: userId={} cause={}", user.getId(), ex.getMessage());
        }
        touch(user.getId());
        log.info("邮箱验证码注册新账号: userId={} email={}", user.getId(), masked(email));
        return doLogin(userService.getById(user.getId()));
    }

    /* ===== 内部 ===== */

    private LoginVO doLogin(VhUser user) {
        StpUtil.login(user.getId(), DEVICE_TYPE);
        return new LoginVO(StpUtil.getTokenValue(),
            UserVO.of(user, roleService.listEnabledRoleCodes(user.getId()),
                fileService.renderUrl(user.getAvatar(), 1)));
    }

    private void touch(Long userId) {
        VhUser patch = new VhUser();
        patch.setId(userId);
        patch.setLastLoginTime(new Date());
        userService.updateById(patch);
    }

    private static String normalizeEmail(String email) {
        if (email == null) {
            throw new BizException("邮箱格式不正确");
        }
        String normalized = email.trim().toLowerCase();
        if (!EMAIL.matcher(normalized).matches()) {
            throw new BizException("邮箱格式不正确");
        }
        return normalized;
    }

    /** 日志打码：邮箱能定位真人，只留前 2 后 3 便于串日志 */
    private static String masked(String email) {
        int at = email.indexOf('@');
        if (at <= 2) {
            return "***" + email.substring(at);
        }
        return email.substring(0, 2) + "***" + email.substring(at);
    }
}
