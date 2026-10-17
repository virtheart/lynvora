package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.github.yulichang.wrapper.MPJLambdaWrapper;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.entity.VhRole;
import com.virtheart.lynvora.entity.VhUserRole;
import com.virtheart.lynvora.entity.dto.RoleCreateDTO;
import com.virtheart.lynvora.entity.vo.RoleVO;
import com.virtheart.lynvora.mapper.VhRoleMapper;
import com.virtheart.lynvora.service.VhRoleService;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class VhRoleServiceImpl extends MPJBaseServiceImpl<VhRoleMapper, VhRole>
    implements VhRoleService {

    /**
     * 一条 SQL 走完：vh_role 内连 vh_user_role 取该用户启用中的角色码。
     *
     * <p>连表侧的 {@code deleted = 0} 显式写出来，不指望框架替中间表补——漏掉它的后果是已撤销的授权仍在放行。
     */
    @Override
    public List<String> listEnabledRoleCodes(Long userId) {
        MPJLambdaWrapper<VhRole> wrapper = new MPJLambdaWrapper<VhRole>()
            .select(VhRole::getCode)
            .innerJoin(VhUserRole.class, VhUserRole::getRoleId, VhRole::getId)
            .eq(VhUserRole::getUserId, userId)
            .eq(VhUserRole::getDeleted, 0)
            .eq(VhRole::getStatus, 1);
        return selectJoinList(VhRole.class, wrapper).stream().map(VhRole::getCode).toList();
    }

    @Override
    public List<RoleVO> listRoles() {
        return list(Wrappers.<VhRole>lambdaQuery().orderByAsc(VhRole::getCreateTime).orderByAsc(VhRole::getId))
            .stream().map(RoleVO::of).toList();
    }

    @Override
    public RoleVO createRole(RoleCreateDTO dto) {
        String code = dto.code().trim();
        long exists = count(Wrappers.<VhRole>lambdaQuery().eq(VhRole::getCode, code));
        if (exists > 0) {
            throw new BizException(409, "角色码 " + code + " 已被占用");
        }
        VhRole role = new VhRole();
        role.setCode(code);
        role.setName(dto.name().trim());
        role.setRemark(dto.remark() == null || dto.remark().isBlank() ? null : dto.remark().trim());
        role.setStatus(1);
        save(role);
        return RoleVO.of(role);
    }
}
