package com.virtheart.lynvora.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.entity.VhUser;
import com.virtheart.lynvora.entity.vo.LoginVO;
import com.virtheart.lynvora.entity.vo.UserVO;
import com.virtheart.lynvora.service.AuthPendingService;
import com.virtheart.lynvora.service.MembershipService;
import com.virtheart.lynvora.service.PartnerService;
import com.virtheart.lynvora.service.PhoneLoginService;
import com.virtheart.lynvora.service.SmsService;
import com.virtheart.lynvora.service.VhFileService;
import com.virtheart.lynvora.service.VhRoleService;
import com.virtheart.lynvora.service.VhUserService;
import java.util.Date;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 手机号短信验证码登录实现。验证码的发送、风控、校验全部委托 SmsService——
 * 这里只管「认人、建号、发票」这些账号语义。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PhoneLoginServiceImpl implements PhoneLoginService {

    private static final String DEVICE_TYPE = "web";

    private final VhUserService userService;
    private final VhRoleService roleService;
    private final VhFileService fileService;
    private final SmsService smsService;
    private final AuthPendingService authPendingService;
    private final PartnerService partnerService;
    private final MembershipService membershipService;

    @Override
    public void sendCode(String phone, String scene, String ip, Long userId) {
        smsService.sendCode(phone, scene, ip, userId);
    }

    @Override
    public LoginOutcome login(String phone, String code, String ip) {
        String normalized = normalizePhone(phone);
        smsService.verify(normalized, code);

        VhUser user = userService.getOne(Wrappers.<VhUser>lambdaQuery()
            .eq(VhUser::getPhone, normalized), false);
        if (user != null) {
            if (!Integer.valueOf(1).equals(user.getStatus())) {
                throw new BizException(403, "账号已停用");
            }
            touch(user.getId());
            return new LoginOutcome(doLogin(user), null);
        }
        String pendingTicket = authPendingService.putPhone(normalized);
        return new LoginOutcome(null, pendingTicket);
    }

    @Override
    @Transactional
    public LoginVO register(String pendingTicket, String nickname, String inviteCode) {
        String phone = authPendingService.takePhone(pendingTicket);
        if (phone == null) {
            throw new BizException("注册会话已过期，请重新验证手机号");
        }
        VhUser holder = userService.getOne(Wrappers.<VhUser>lambdaQuery()
            .eq(VhUser::getPhone, phone), false);
        if (holder != null) {
            touch(holder.getId());
            return doLogin(holder);
        }
        VhUser user = new VhUser();
        user.setPhone(phone);
        user.setNickname(nickname == null || nickname.isBlank() ? "手机用户" : nickname.trim());
        user.setStatus(1);
        boolean created = true;
        try {
            userService.save(user);
        } catch (DuplicateKeyException ex) {
            VhUser raced = userService.getOne(Wrappers.<VhUser>lambdaQuery()
                .eq(VhUser::getPhone, phone), false);
            if (raced == null) {
                throw new BizException(409, "该手机号已被其他账号使用（可能是已注销账号）");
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
            userService.grantRoleByCode(user.getId(), BuiltInRole.USER_CODE);
        } catch (Exception ex) {
            log.warn("注册补默认角色失败: userId={} cause={}", user.getId(), ex.getMessage());
        }
        touch(user.getId());
        log.info("手机号验证码注册新账号: userId={} phone={}", user.getId(), mask(phone));
        return doLogin(userService.getById(user.getId()));
    }

    @Override
    public String verifyOnly(String phone, String code, String ip) {
        String normalized = normalizePhone(phone);
        smsService.verify(normalized, code);
        return authPendingService.putPhone(normalized);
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

    private static String normalizePhone(String phone) {
        if (phone == null || !phone.trim().matches("^1[3-9]\\d{9}$")) {
            throw new BizException("手机号格式不正确");
        }
        return phone.trim();
    }

    private static String mask(String phone) {
        return phone.substring(0, 3) + "****" + phone.substring(7);
    }
}
