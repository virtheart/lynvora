package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhDict;

/** 字典节点出参。前端按 parentId 组装树，后端不拼嵌套结构 */
public record DictVO(Long id, String type, Long parentId, String code, String name, Integer level, Integer sort,
                     Integer status) {

    public static DictVO of(VhDict dict) {
        return new DictVO(dict.getId(), dict.getType(), dict.getParentId(), dict.getCode(), dict.getName(),
            dict.getLevel(), dict.getSort(), dict.getStatus());
    }
}
