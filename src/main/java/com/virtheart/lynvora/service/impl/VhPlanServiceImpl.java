package com.virtheart.lynvora.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.yulichang.base.MPJBaseServiceImpl;
import com.virtheart.lynvora.entity.VhPlan;
import com.virtheart.lynvora.entity.vo.PlanVO;
import com.virtheart.lynvora.mapper.VhPlanMapper;
import com.virtheart.lynvora.service.VhPlanService;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class VhPlanServiceImpl extends MPJBaseServiceImpl<VhPlanMapper, VhPlan> implements VhPlanService {

    @Override
    public List<PlanVO> listEnabled() {
        return list(Wrappers.<VhPlan>lambdaQuery()
            .eq(VhPlan::getStatus, 1)
            .orderByAsc(VhPlan::getPrice)
            .orderByAsc(VhPlan::getId))
            .stream().map(PlanVO::of).toList();
    }
}
