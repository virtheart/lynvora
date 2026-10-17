package com.virtheart.lynvora.controller;

import cn.dev33.satoken.stp.StpUtil;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.CreditPurchaseDTO;
import com.virtheart.lynvora.entity.vo.AgentCreditVO;
import com.virtheart.lynvora.entity.vo.CreditPurchaseVO;
import com.virtheart.lynvora.service.AgentCreditService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 我的 Agent 额度：余额、流水与购买。
 *
 * <p>10 元 = 1000 Credits，最低 1 元。当前没有接支付网关，购买接口调用即入账——
 * 开发期行为，接支付后要改成下单 + 回调确认。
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

    @PostMapping("/purchase")
    public Result<CreditPurchaseVO> purchase(@Valid @RequestBody CreditPurchaseDTO dto) {
        return Result.ok(agentCreditService.purchase(StpUtil.getLoginIdAsLong(), dto.amountYuan()));
    }
}
