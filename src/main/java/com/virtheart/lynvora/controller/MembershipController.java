package com.virtheart.lynvora.controller;

import cn.dev33.satoken.stp.StpUtil;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.vo.MembershipVO;
import com.virtheart.lynvora.service.MembershipService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 我的会员。只能看自己的，不存在"按 id 查别人"的入口。
 *
 * <p>购买走 {@code POST /order}（kind=membership）：先下单、跳支付宝、回调验签通过才发放。
 * 这里不再提供"调用即生效"的订阅入口——那等于谁都能白拿会员。
 */
@RestController
@RequestMapping("/membership")
@RequiredArgsConstructor
public class MembershipController {

    private final MembershipService membershipService;

    /** 没买过时 data 为 null，前端按未开通展示 */
    @GetMapping("/me")
    public Result<MembershipVO> me() {
        return Result.ok(membershipService.current(StpUtil.getLoginIdAsLong()));
    }
}
