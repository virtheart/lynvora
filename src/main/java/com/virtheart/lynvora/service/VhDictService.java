package com.virtheart.lynvora.service;

import com.github.yulichang.base.MPJBaseService;
import com.virtheart.lynvora.entity.VhDict;
import com.virtheart.lynvora.entity.dto.DictDTO;
import com.virtheart.lynvora.entity.vo.DictVO;
import java.util.List;

public interface VhDictService extends MPJBaseService<VhDict> {

    /**
     * 某一类型的全部节点，扁平返回（前端按 parentId 组树）。
     *
     * @param onlyEnabled 只给启用的：前台下拉用 true，后台管理用 false
     */
    List<DictVO> listByType(String type, boolean onlyEnabled);

    /** 新建或修改。层级由父节点推导；同一类型内 code 唯一 */
    DictVO upsert(DictDTO dto);

    void setStatus(Long id, Integer status);

    /** 删除。有子项或被业务数据引用时拒绝 */
    void remove(Long id);
}
