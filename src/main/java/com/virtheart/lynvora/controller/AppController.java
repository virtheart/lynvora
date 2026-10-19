package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.annotation.SaIgnore;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.AppEntryUpdateDTO;
import com.virtheart.lynvora.entity.vo.AppEntryVO;
import com.virtheart.lynvora.entity.vo.AppVersionVO;
import com.virtheart.lynvora.entity.vo.FileVO;
import com.virtheart.lynvora.service.AppService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 扫码入口：小程序码与 App 版本的后台管理 + 前台读取。
 *
 * <p>整类默认要管理员（{@code @SaCheckRole} 挂在类上），只有 {@link #entry()} 用
 * {@code @SaIgnore} 放行匿名——首页扫码模块和 /download 落地页都要读它，
 * 而出参里只有现签链接与公开的下载信息，没有对象名和管理痕迹。
 */
@RestController
@RequestMapping("/app")
@RequiredArgsConstructor
@SaCheckRole(BuiltInRole.ADMIN_CODE)
public class AppController {

    private final AppService appService;

    /**
     * 公开读：首页扫码模块（小程序码 + App 下载码目标）与 /download 落地页共用。
     */
    @SaIgnore
    @GetMapping("/entry")
    public Result<AppEntryVO> entry() {
        return Result.ok(appService.entry());
    }

    /**
     * 上传（替换）小程序码。只收图片（VhFileService 白名单），
     * 微信/抖音的小程序码图片从各自开放平台下载后原样上传即可。
     *
     * @param platform wechat / douyin
     */
    @PostMapping("/miniprogram-qr/{platform}")
    public Result<FileVO> uploadMiniprogramQr(@PathVariable String platform,
                                              @RequestParam("file") MultipartFile file) {
        return Result.ok(appService.uploadMiniprogramQr(platform, file));
    }

    @DeleteMapping("/miniprogram-qr/{platform}")
    public Result<Void> removeMiniprogramQr(@PathVariable String platform) {
        appService.removeMiniprogramQr(platform);
        return Result.ok();
    }

    /** 更新扫码入口设置（一期只有 iOS 应用商店地址） */
    @PutMapping("/entry")
    public Result<Void> updateEntry(@Valid @RequestBody AppEntryUpdateDTO dto) {
        appService.updateEntry(dto.iosStoreUrl());
        return Result.ok();
    }

    /** 后台版本列表：含已下线，按内部版本号倒序 */
    @GetMapping("/version")
    public Result<List<AppVersionVO>> versions() {
        return Result.ok(appService.listVersions());
    }

    /**
     * 上传新版本。enabled=true 直接顶掉当前启用版；APK 上限跟随全局 multipart 配置。
     */
    @PostMapping("/version")
    public Result<Long> uploadVersion(@RequestParam("file") MultipartFile file,
                                      @RequestParam String versionName,
                                      @RequestParam Integer versionCode,
                                      @RequestParam(required = false) String releaseNotes,
                                      @RequestParam(defaultValue = "true") boolean enabled) {
        return Result.ok(
            appService.uploadVersion(file, versionName, versionCode, releaseNotes, enabled));
    }

    @PatchMapping("/version/{id}/status")
    public Result<Void> setVersionStatus(@PathVariable Long id, @RequestParam boolean enabled) {
        appService.setVersionEnabled(id, enabled);
        return Result.ok();
    }

    @DeleteMapping("/version/{id}")
    public Result<Void> removeVersion(@PathVariable Long id) {
        appService.removeVersion(id);
        return Result.ok();
    }
}
