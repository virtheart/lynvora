package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.RoleCreateDTO;
import com.virtheart.lynvora.entity.vo.RoleVO;
import com.virtheart.lynvora.service.VhRoleService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 角色管理。整类只对管理员开放：角色码就是后台权限的字面量 */
@RestController
@RequestMapping("/role")
@RequiredArgsConstructor
@SaCheckRole(BuiltInRole.ADMIN_CODE)
public class RoleController {

    private final VhRoleService roleService;

    @GetMapping
    public Result<List<RoleVO>> list() {
        return Result.ok(roleService.listRoles());
    }

    @PostMapping
    public Result<RoleVO> create(@Valid @RequestBody RoleCreateDTO dto) {
        return Result.ok(roleService.createRole(dto));
    }
}
