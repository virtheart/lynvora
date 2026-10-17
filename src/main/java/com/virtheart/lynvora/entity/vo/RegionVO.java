package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhRegion;

/** 行政区划出参。前端按 parentId 组装省-市树 */
public record RegionVO(Long id, Long parentId, String adcode, String name, String shortName, Integer level,
                       Integer sort, Integer status) {

    public static RegionVO of(VhRegion region) {
        return new RegionVO(region.getId(), region.getParentId(), region.getAdcode(), region.getName(),
            region.getShortName(), region.getLevel(), region.getSort(), region.getStatus());
    }
}
