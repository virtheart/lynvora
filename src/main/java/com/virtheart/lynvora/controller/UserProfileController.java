package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.stp.StpUtil;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.ProfileUpdateDTO;
import com.virtheart.lynvora.entity.vo.ProfileAvatarVO;
import com.virtheart.lynvora.entity.vo.ProfileVO;
import com.virtheart.lynvora.service.UserProfileService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 个人信息端点。userId 从会话取，路径里不出现别人的 id。
 *
 * <p>只有读取与「本人直接编辑」两类。AI 发起的修改走 AgentScope 权限 HITL：
 * 模型调用 update_profile 时回合暂停，用户在会话里确认后工具才真正执行。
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

    /** 个人照片：直接上传文件，服务端写入头像后回一条可渲染链接 */
    @PostMapping("/avatar")
    public Result<ProfileAvatarVO> updateAvatar(@RequestParam("file") MultipartFile file) {
        return Result.ok(new ProfileAvatarVO(
            profileService.updateAvatar(StpUtil.getLoginIdAsLong(), file)));
    }

}
