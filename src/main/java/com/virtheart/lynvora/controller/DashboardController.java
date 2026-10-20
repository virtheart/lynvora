package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.vo.DashboardVO;
import com.virtheart.lynvora.service.DashboardService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 后台仪表盘。整类只要管理员：这里有全站经营数据，比用户列表更敏感。
 *
 * <p>只有一个读接口，一次返回一屏：前端的每张卡片都来自同一次快照，
 * 不会出现「KPI 说今天 18 人、趋势图最后一天 17 人」这种自相矛盾。
 */
@RestController
@RequestMapping("/admin")
@RequiredArgsConstructor
@SaCheckRole(BuiltInRole.ADMIN_CODE)
public class DashboardController {

    private final DashboardService dashboardService;

    /**
     * @param days 统计窗口，7 或 30；其余值按 7 处理（不做报错，这不是用户输入）
     */
    @GetMapping("/dashboard")
    public Result<DashboardVO> overview(@RequestParam(defaultValue = "7") int days) {
        return Result.ok(dashboardService.overview(days));
    }
}
