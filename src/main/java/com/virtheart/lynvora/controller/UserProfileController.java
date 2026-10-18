package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.stp.StpUtil;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.ProfileUpdateDTO;
import com.virtheart.lynvora.entity.vo.ProfileVO;
import com.virtheart.lynvora.service.UserProfileService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 个人信息端点。userId 从会话取，路径里不出现别人的 id。
 *
 * <p>只有读取与「本人直接编辑」两类。AI 发起的修改不在这里：它先落
 * vh_agent_action，用户点确认卡片后由 /agent/actions/{id}/apply 执行。
 */
@RestController
@RequestMapping("/profile")
@RequiredArgsConstructor
@SaCheckLogin
public class UserProfileController {

    private final UserProfileService profileService;

    @GetMapping
    public Result<ProfileVO> get() {
        return Result.ok(profileService.get(StpUtil.getLoginIdAsLong()));
    }

    @PutMapping
    public Result<ProfileVO> update(@RequestBody ProfileUpdateDTO dto) {
        return Result.ok(profileService.updateBasic(StpUtil.getLoginIdAsLong(), dto));
    }

}
