package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.stp.StpUtil;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.vo.NotificationPageVO;
import com.virtheart.lynvora.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 站内通知（需登录）。userId 一律取会话，路径里不出现别人的 id。
 */
@RestController
@RequestMapping("/notifications")
@RequiredArgsConstructor
@SaCheckLogin
public class NotificationController {

    private final NotificationService notificationService;

    @GetMapping
    public Result<NotificationPageVO> mine(
        @RequestParam(required = false) String type,
        @RequestParam(defaultValue = "1") Integer pageNum,
        @RequestParam(defaultValue = "20") Integer pageSize) {
        return Result.ok(notificationService.mine(
            StpUtil.getLoginIdAsLong(), type, pageNum, pageSize));
    }

    @PostMapping("/read-all")
    public Result<Void> readAll() {
        notificationService.markAllRead(StpUtil.getLoginIdAsLong());
        return Result.ok();
    }

    @PatchMapping("/{id}/read")
    public Result<Void> readOne(@PathVariable Long id) {
        notificationService.markRead(StpUtil.getLoginIdAsLong(), id);
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    public Result<Void> remove(@PathVariable Long id) {
        notificationService.remove(StpUtil.getLoginIdAsLong(), id);
        return Result.ok();
    }
}
