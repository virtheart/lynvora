package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhRole;
import java.util.Date;

/** 角色出参，对应前端 RoleRow */
public record RoleVO(Long id, String code, String name, String remark, Integer status, Date createTime,
                     Date updateTime) {

    public static RoleVO of(VhRole role) {
        return new RoleVO(role.getId(), role.getCode(), role.getName(), role.getRemark(), role.getStatus(),
            role.getCreateTime(), role.getUpdateTime());
    }
}
