package com.virtheart.lynvora.core.security;

import cn.dev33.satoken.stp.StpInterface;
import com.virtheart.lynvora.service.VhRoleService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Sa-Token 的角色与权限数据来源，{@code @SaCheckRole} 每次校验都会走这里。
 *
 * <p>登录主体就是 {@code AuthController#login} 传给 {@code StpUtil.login} 的用户 id，
 * 所以 loginId 直接当 {@code vh_user.id} 用，不引入第二套主体标识。
 */
@Component
@RequiredArgsConstructor
public class StpInterfaceImpl implements StpInterface {

    private final VhRoleService roleService;

    /**
     * 一期只做角色控制，没有权限（菜单/按钮）表，返回空列表而不是 null——Sa-Token 会遍历返回值，null 直接 NPE。
     */
    @Override
    public List<String> getPermissionList(Object loginId, String loginType) {
        return List.of();
    }

    /**
     * 返回该用户启用中的角色码，与登录出参里的 roles 同一条查询。
     */
    @Override
    public List<String> getRoleList(Object loginId, String loginType) {
        return roleService.listEnabledRoleCodes(Long.valueOf(loginId.toString()));
    }
}
