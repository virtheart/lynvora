package com.virtheart.lynvora.service;

import com.github.yulichang.base.MPJBaseService;
import com.virtheart.lynvora.entity.VhPlan;
import com.virtheart.lynvora.entity.vo.PlanVO;
import java.util.List;

public interface VhPlanService extends MPJBaseService<VhPlan> {

    /** 上架中的套餐，按价格升序 */
    List<PlanVO> listEnabled();
}
