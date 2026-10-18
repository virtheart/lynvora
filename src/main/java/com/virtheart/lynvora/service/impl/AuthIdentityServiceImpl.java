package com.virtheart.lynvora.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.entity.VhUser;
import com.virtheart.lynvora.entity.vo.LoginVO;
import com.virtheart.lynvora.entity.vo.UserVO;
import com.virtheart.lynvora.service.AuthIdentityService;
import com.virtheart.lynvora.service.AuthPendingService;
import com.virtheart.lynvora.service.ExternalLoginService;
import com.virtheart.lynvora.service.VhFileService;
import com.virtheart.lynvora.service.VhRoleService;
import com.virtheart.lynvora.service.VhUserService;
import java.util.Date;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 身份 + 邮箱两条待定票据的合流实现。
 *
 * <p>取票据的顺序有讲究：先取邮箱（查得到账号才继续），再取身份。
 * 邮箱不存在账号时身份票据必须原样放回（put 回去），让用户改走注册那条路时不用重新扫码。
 */
@Service
@RequiredArgsConstructor
public class AuthIdentityServiceImpl implements AuthIdentityService {

    private static final String DEVICE_TYPE = "web";

    private final AuthPendingService authPendingService;
    private final ExternalLoginService externalLoginService;
    private final VhUserService userService;
    private final VhRoleService roleService;
    private final VhFileService fileService;

    @Override
    @Transactional
    public LoginVO bindIdentityToEmail(String identityPendingTicket, String emailPendingTicket) {
        AuthPendingService.Identity identity = authPendingService.takeIdentity(identityPendingTicket);
        if (identity == null) {
            throw new BizException(401, "扫码会话已过期，请重新扫码");
        }
        String email = authPendingService.takeEmail(emailPendingTicket);
        if (email == null) {
            // 身份票据放回去：用户接下来大概率去走注册，不用再扫一次
            authPendingService.putIdentity(identity);
            throw new BizException(401, "邮箱验证会话已过期，请重新验证邮箱");
        }
        VhUser user = userService.getOne(Wrappers.<VhUser>lambdaQuery()
            .eq(VhUser::getEmail, email), false);
        if (user == null) {
            authPendingService.putIdentity(identity);
            throw BizException.notFound("该邮箱还没有账号，可选择注册新账号");
        }

        externalLoginService.bindIdentity(user.getId(), identity);
        StpUtil.login(user.getId(), DEVICE_TYPE);
        VhUser patch = new VhUser();
        patch.setId(user.getId());
        patch.setLastLoginTime(new Date());
        userService.updateById(patch);
        return new LoginVO(StpUtil.getTokenValue(),
            UserVO.of(userService.getById(user.getId()),
                roleService.listEnabledRoleCodes(user.getId()),
                fileService.renderUrl(user.getAvatar(), 1)));
    }

    @Override
    @Transactional
    public LoginVO bindIdentityToPhone(String identityPendingTicket, String phonePendingTicket) {
        AuthPendingService.Identity identity = authPendingService.takeIdentity(identityPendingTicket);
        if (identity == null) {
            throw new BizException(401, "扫码会话已过期，请重新扫码");
        }
        String phone = authPendingService.takePhone(phonePendingTicket);
        if (phone == null) {
            // 身份票据放回去：用户改走注册时不用重新扫码
            authPendingService.putIdentity(identity);
            throw new BizException(401, "手机号验证会话已过期，请重新验证");
        }
        VhUser user = userService.getOne(Wrappers.<VhUser>lambdaQuery()
            .eq(VhUser::getPhone, phone), false);
        if (user == null) {
            authPendingService.putIdentity(identity);
            throw BizException.notFound("该手机号还没有账号，可选择注册新账号");
        }

        externalLoginService.bindIdentity(user.getId(), identity);
        StpUtil.login(user.getId(), DEVICE_TYPE);
        VhUser patch = new VhUser();
        patch.setId(user.getId());
        patch.setLastLoginTime(new Date());
        userService.updateById(patch);
        return new LoginVO(StpUtil.getTokenValue(),
            UserVO.of(userService.getById(user.getId()),
                roleService.listEnabledRoleCodes(user.getId()),
                fileService.renderUrl(user.getAvatar(), 1)));
    }
}
