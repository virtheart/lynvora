package com.virtheart.lynvora.service;

import com.github.yulichang.base.MPJBaseService;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.entity.VhPosition;
import com.virtheart.lynvora.entity.dto.PositionDTO;
import com.virtheart.lynvora.entity.vo.PositionVO;

public interface VhPositionService extends MPJBaseService<VhPosition> {

    /** 岗位分页：keyword 匹配职位名；每行带主体简称与全称 */
    PageResult<PositionVO> pagePositions(String keyword, long pageNum, long pageSize);

    /** 新建或修改。{@code id} 为空即新建；所属主体必须存在 */
    PositionVO upsert(PositionDTO dto);

    /** 上架/下架。下架不是删除，前台不展示而已 */
    void setStatus(Long id, Integer status);

    /** 删除。逻辑删除，前台立即不可见 */
    void remove(Long id);
}
