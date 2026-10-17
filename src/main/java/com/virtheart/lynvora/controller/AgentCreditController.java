package com.virtheart.lynvora.controller;

import cn.dev33.satoken.stp.StpUtil;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.vo.AgentCreditVO;
import com.virtheart.lynvora.service.AgentCreditService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 我的 Agent 额度：余额与流水。
 *
 * <p>购买走 {@code POST /order}（kind=credit）：10 元 = 1000 Credits，最低 1 元，
 * 下单后跳支付宝、回调验签通过才写流水。这里不再提供"调用即入账"的入口。
 */
@RestController
@RequestMapping("/agent/credits")
@RequiredArgsConstructor
public class AgentCreditController {

    private final AgentCreditService agentCreditService;

    /** 首次访问会补发新人额度，所以这个接口同时承担"开户" */
    @GetMapping("/me")
    public Result<AgentCreditVO> me() {
        return Result.ok(agentCreditService.myCredits(StpUtil.getLoginIdAsLong()));
    }
}
