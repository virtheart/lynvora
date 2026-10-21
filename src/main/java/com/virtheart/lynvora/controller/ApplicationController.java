package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.stp.StpUtil;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.ApplicationCreateDTO;
import com.virtheart.lynvora.entity.dto.ApplicationEventDTO;
import com.virtheart.lynvora.entity.dto.ApplicationResumeDTO;
import com.virtheart.lynvora.entity.vo.ApplicationBriefVO;
import com.virtheart.lynvora.entity.vo.ApplicationVO;
import com.virtheart.lynvora.entity.vo.MembershipVO;
import com.virtheart.lynvora.service.ApplicationService;
import com.virtheart.lynvora.service.MembershipService;
import com.virtheart.lynvora.service.ResumeService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 求职进展（需登录）。
 *
 * <p>userId 一律从会话取，路径里不出现别人的 id——这类"我的数据"接口一旦允许传 userId，
 * 少一个判断就是越权。免费版有条数上限，会员不限。
 */
@RestController
@RequestMapping("/applications")
@RequiredArgsConstructor
@SaCheckLogin
public class ApplicationController {

    private final ApplicationService applicationService;
    private final MembershipService membershipService;
    private final ResumeService resumeService;

    @GetMapping
    public Result<List<ApplicationVO>> mine() {
        return Result.ok(applicationService.mine(StpUtil.getLoginIdAsLong()));
    }

    @PostMapping
    public Result<ApplicationVO> create(@Valid @RequestBody ApplicationCreateDTO dto) {
        return Result.ok(applicationService.create(StpUtil.getLoginIdAsLong(), dto.positionId(), isMember()));
    }

    @PostMapping("/{id}/events")
    public Result<ApplicationVO> addEvent(@PathVariable Long id, @Valid @RequestBody ApplicationEventDTO dto) {
        return Result.ok(applicationService.addEvent(StpUtil.getLoginIdAsLong(), id, dto));
    }

    @PutMapping("/{id}/resume")
    public Result<ApplicationVO> bindResume(@PathVariable Long id, @Valid @RequestBody ApplicationResumeDTO dto) {
        return Result.ok(resumeService.linkApplication(StpUtil.getLoginIdAsLong(), id, dto.resumeId(),
            dto.versionNo()));
    }

    @DeleteMapping("/{id}")
    public Result<Void> remove(@PathVariable Long id) {
        applicationService.remove(StpUtil.getLoginIdAsLong(), id);
        return Result.ok();
    }

    @GetMapping("/by-position/{positionId}")
    public Result<ApplicationBriefVO> brief(@PathVariable Long positionId) {
        return Result.ok(applicationService.brief(StpUtil.getLoginIdAsLong(), positionId));
    }

    private boolean isMember() {
        MembershipVO membership = membershipService.current(StpUtil.getLoginIdAsLong());
        return membership != null && membership.active();
    }
}
