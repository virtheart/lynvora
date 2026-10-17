package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.vo.FileVO;
import com.virtheart.lynvora.service.VhFileService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 通用文件接口。Sa-Token 默认全路径要登录，这里不额外放行匿名口子。
 *
 * <p>业务侧不需要来这儿二次换取链接：出参的 {@code url} 已可直接渲染，头像这类字段由各自的业务接口内联带回。
 */
@RestController
@RequestMapping("/file")
@RequiredArgsConstructor
public class FileController {

    private final VhFileService vhFileService;

    /**
     * 上传文件。
     *
     * @param scene 业务场景码，决定对象名前缀，默认 common
     */
    @PostMapping
    public Result<FileVO> upload(@RequestParam("file") MultipartFile file,
                                 @RequestParam(value = "scene", required = false) String scene) {
        return Result.ok(vhFileService.upload(file, scene));
    }

    /**
     * 按编号取文件信息，并换一条新的可渲染链接。
     */
    @GetMapping("/{id}")
    public Result<FileVO> info(@PathVariable Long id) {
        return Result.ok(vhFileService.info(id));
    }

    /**
     * 删除文件：对象与台账记录一起清掉。
     */
    @DeleteMapping("/{id}")
    @SaCheckRole(BuiltInRole.ADMIN_CODE)
    public Result<Void> remove(@PathVariable Long id) {
        vhFileService.remove(id);
        return Result.ok();
    }
}
