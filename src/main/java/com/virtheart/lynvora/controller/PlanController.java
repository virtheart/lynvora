package com.virtheart.lynvora.controller;

import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.vo.PlanVO;
import com.virtheart.lynvora.service.VhPlanService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 会员套餐目录。登录即可看：这是货架，不是管理接口。
 *
 * <p>价格与有效期以库里为准，前端不硬编码 29.9——改价不该要发版。
 */
@RestController
@RequestMapping("/plan")
@RequiredArgsConstructor
public class PlanController {

    private final VhPlanService planService;

    @GetMapping
    public Result<List<PlanVO>> list() {
        return Result.ok(planService.listEnabled());
    }
}
