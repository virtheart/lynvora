package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.WechatBindDTO;
import com.virtheart.lynvora.entity.vo.UserVO;
import jakarta.validation.Valid;
import com.virtheart.lynvora.service.VhRoleService;
import com.virtheart.lynvora.service.VhUserService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 账号管理。整类只要管理员：这一类接口能改别人的状态与角色，错放给普通用户等于把后台交出去。
 *
 * <p>Sa-Token 默认全路径要登录，这里的 {@code @SaCheckRole} 是在「已登录」之上再加一层。
 */
@RestController
@RequestMapping("/user")
@RequiredArgsConstructor
@SaCheckRole(BuiltInRole.ADMIN_CODE)
public class UserController {

    private final VhUserService userService;
    private final VhRoleService roleService;

    /** 分页。keyword 同时匹配昵称、登录名与手机号 */
    @GetMapping
    public Result<PageResult<UserVO>> page(@RequestParam(defaultValue = "1") long pageNum,
                                           @RequestParam(defaultValue = "20") long pageSize,
                                           @RequestParam(required = false) String keyword) {
        return Result.ok(userService.pageUsers(keyword, pageNum, pageSize));
    }

    /** 启用/禁用。禁用可逆，不是删除 */
    @PatchMapping("/{id}/status")
    public Result<Void> setEnabled(@PathVariable Long id, @RequestParam boolean enabled) {
        userService.setEnabled(id, enabled);
        return Result.ok();
    }

    /** 该账号当前启用中的角色码 */
    @GetMapping("/{id}/roles")
    public Result<List<String>> roles(@PathVariable Long id) {
        return Result.ok(roleService.listEnabledRoleCodes(id));
    }

    @PostMapping("/{id}/roles/{roleId}")
    public Result<Void> grant(@PathVariable Long id, @PathVariable Long roleId) {
        userService.grantRole(id, roleId);
        return Result.ok();
    }

    @DeleteMapping("/{id}/roles/{roleId}")
    public Result<Void> revoke(@PathVariable Long id, @PathVariable Long roleId) {
        userService.revokeRole(id, roleId);
        return Result.ok();
    }

    /**
     * 代绑微信（运维修复入口）。
     *
     * <p>只接受已取得的 unionid。注意这条权限等同于"能以该用户身份扫码登录"，
     * 因此只放在管理员接口下；用户自助绑定不能把 unionid 交给客户端填
     * （否则可以先占住别人的微信），必须走微信授权用 code 换 unionid 那条路。
     */
    @PutMapping("/{id}/wechat")
    public Result<Void> bindWechat(@PathVariable Long id, @Valid @RequestBody WechatBindDTO dto) {
        userService.bindWechat(id, dto.unionId());
        return Result.ok();
    }

    /** 解绑微信：解绑后这个微信才可用于别的账号，账号本身也可以换绑 */
    @DeleteMapping("/{id}/wechat")
    public Result<Void> unbindWechat(@PathVariable Long id) {
        userService.unbindWechat(id);
        return Result.ok();
    }
}
