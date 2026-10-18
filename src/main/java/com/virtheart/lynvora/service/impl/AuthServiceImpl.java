package com.virtheart.lynvora.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.entity.VhUser;
import com.virtheart.lynvora.entity.dto.LoginDTO;
import com.virtheart.lynvora.entity.vo.LoginVO;
import com.virtheart.lynvora.entity.vo.UserVO;
import com.virtheart.lynvora.service.AuthService;
import com.virtheart.lynvora.service.VhFileService;
import com.virtheart.lynvora.service.VhRoleService;
import com.virtheart.lynvora.service.VhUserService;
import java.util.Date;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    /**
     * 账号密码登录只发生在浏览器（后台登录页），与微信扫码那条路用同一个标记。
     *
     * <p>设备类型是服务端给会话打的标签，不从入参取：让客户端声明，等于让调用方
     * 决定自己的会话归属，而 Sa-Token 对 device 是必填的，漏传就直接抛异常。
     */
    private static final String DEVICE_TYPE = "web";

    private final VhUserService vhUserService;
    private final VhRoleService vhRoleService;
    private final VhFileService vhFileService;
    private final PasswordEncoder passwordEncoder;

    /**
     * 密码登录：标识符可以是 账号 / 邮箱 / 手机号，按形状自动识别。
     * 总开关 auth.method.password 由后台控制；且账号必须设置过密码才能走这条
     * （扫码 / 验证码注册的账号密码为空，不能凭空猜）。
     */
    @Override
    public LoginVO login(LoginDTO dto) {
        // 密码登录不再被开关硬性拦截：后台登录（/console/login）也走这个端点，
        // 开关只控制前台登录页是否展示「密码」tab——把后台钥匙挂在这开关上等于自锁
        String identifier = dto.username() == null ? "" : dto.username().trim();
        if (identifier.isEmpty() || dto.password() == null || dto.password().isEmpty()) {
            throw new BizException(401, "账号或密码不正确");
        }
        String column = identifierType(identifier);
        VhUser user = vhUserService.getOne(Wrappers.<VhUser>query()
            .eq(column, identifier.toLowerCase()), false);
        // 账号不存在与密码错误回同一句话：分开说等于告诉对方这个账号存在
        if (user == null || user.getPassword() == null || user.getPassword().isBlank()
            || !passwordEncoder.matches(dto.password(), user.getPassword())) {
            throw new BizException(401, "账号或密码不正确");
        }
        if (!Integer.valueOf(1).equals(user.getStatus())) {
            throw new BizException(403, "账号已停用");
        }
        StpUtil.login(user.getId(), DEVICE_TYPE);

        VhUser touch = new VhUser();
        touch.setId(user.getId());
        touch.setLastLoginTime(new Date());
        vhUserService.updateById(touch);

        return new LoginVO(StpUtil.getTokenValue(), toUserVO(user));
    }

    /** 标识符形状识别：邮箱 / 手机号 / 账号名，列名从这里出（值已 trim） */
    private static String identifierType(String identifier) {
        if (identifier.contains("@") && identifier.matches("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+")) {
            return "email";
        }
        if (identifier.matches("^1[3-9]\\d{9}$")) {
            return "phone";
        }
        return "username";
    }

    @Override
    public UserVO currentAccount() {
        VhUser user = vhUserService.getById(StpUtil.getLoginIdAsLong());
        if (user == null) {
            throw BizException.notFound("账号不存在");
        }
        return toUserVO(user);
    }

    @Override
    public void logout() {
        StpUtil.logout();
    }

    /**
     * 角色码每次回源，不缓存：授权改动要立刻体现在登录态上。
     *
     * <p>头像库里存的是对象名，出参换成带签名的可渲染链接；1 天够用，因为前端每次进页面都会回源一次本接口。
     */
    private UserVO toUserVO(VhUser user) {
        List<String> roles = vhRoleService.listEnabledRoleCodes(user.getId());
        return UserVO.of(user, roles, vhFileService.renderUrl(user.getAvatar(), 1));
    }
}
