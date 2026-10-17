package com.virtheart.lynvora.controller;

import cn.dev33.satoken.stp.StpUtil;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.MembershipSubscribeDTO;
import com.virtheart.lynvora.entity.vo.MembershipVO;
import com.virtheart.lynvora.service.MembershipService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 我的会员。只能看和买自己的，不存在"按 id 查别人"的入口。
 *
 * <p>当前没有接支付网关，订阅接口调用即生效——开发期行为，接支付后要改成下单 + 回调确认。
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

    @PostMapping("/subscribe")
    public Result<MembershipVO> subscribe(@Valid @RequestBody MembershipSubscribeDTO dto) {
        return Result.ok(membershipService.subscribe(StpUtil.getLoginIdAsLong(), dto.planId()));
    }
}
