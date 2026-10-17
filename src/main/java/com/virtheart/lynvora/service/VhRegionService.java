package com.virtheart.lynvora.service;

import com.github.yulichang.base.MPJBaseService;
import com.virtheart.lynvora.entity.VhRegion;
import com.virtheart.lynvora.entity.dto.RegionDTO;
import com.virtheart.lynvora.entity.vo.RegionVO;
import java.util.List;

public interface VhRegionService extends MPJBaseService<VhRegion> {

    /**
     * 全部行政区划，扁平返回（前端按 parentId 组树）。
     *
     * @param onlyEnabled 只给启用的：前台城市下拉用 true，后台管理用 false
     */
    List<RegionVO> listAll(boolean onlyEnabled);

    /** 新建或修改。层级由父级推导；adcode 全局唯一 */
    RegionVO upsert(RegionDTO dto);

    void setStatus(Long id, Integer status);

    /** 删除。有下级或被岗位引用时拒绝 */
    void remove(Long id);
}
