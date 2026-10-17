package com.virtheart.lynvora.service;

import com.github.yulichang.base.MPJBaseService;
import com.virtheart.lynvora.entity.VhRole;
import com.virtheart.lynvora.entity.dto.RoleCreateDTO;
import com.virtheart.lynvora.entity.vo.RoleVO;
import java.util.List;

public interface VhRoleService extends MPJBaseService<VhRole> {

    /**
     * 取该用户启用中的角色码，供登录出参与 {@code @SaCheckRole} 校验共用同一份查询。
     *
     * @param userId 用户ID，即 Sa-Token 的 loginId
     * @return 角色码列表，没有授权时返回空列表而不是 null
     */
    List<String> listEnabledRoleCodes(Long userId);

    /** 全部角色，新建的排后面 */
    List<RoleVO> listRoles();

    /** 新建角色。角色码重复直接 409，不靠库的唯一索引兜底 */
    RoleVO createRole(RoleCreateDTO dto);
}
