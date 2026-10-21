package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.ResumeTemplateDTO;
import com.virtheart.lynvora.entity.vo.ResumeTemplateAdminVO;
import com.virtheart.lynvora.service.ResumeTemplateService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 简历模板管理。管理员只维护模板与看聚合使用数，
 * 这里没有任何读取用户简历内容的入口。
 */
@RestController
@RequestMapping("/resume-template")
@RequiredArgsConstructor
@SaCheckRole(BuiltInRole.ADMIN_CODE)
public class ResumeTemplateAdminController {

    private final ResumeTemplateService templateService;

    @GetMapping
    public Result<PageResult<ResumeTemplateAdminVO>> page(@RequestParam(defaultValue = "1") long pageNum,
                                                          @RequestParam(defaultValue = "20") long pageSize,
                                                          @RequestParam(required = false) String keyword,
                                                          @RequestParam(required = false) String categoryCode,
                                                          @RequestParam(required = false) String tier,
                                                          @RequestParam(required = false) Integer status) {
        return Result.ok(templateService.page(keyword, categoryCode, tier, status, pageNum, pageSize));
    }

    @PostMapping
    public Result<ResumeTemplateAdminVO> create(@Valid @RequestBody ResumeTemplateDTO dto) {
        return Result.ok(templateService.create(dto));
    }

    @GetMapping("/{id}")
    public Result<ResumeTemplateAdminVO> detail(@PathVariable Long id) {
        return Result.ok(templateService.detail(id));
    }

    @PutMapping("/{id}")
    public Result<ResumeTemplateAdminVO> update(@PathVariable Long id,
                                                @Valid @RequestBody ResumeTemplateDTO dto) {
        return Result.ok(templateService.update(id, dto));
    }

    @PostMapping("/{id}/publish")
    public Result<ResumeTemplateAdminVO> publish(@PathVariable Long id) {
        return Result.ok(templateService.publish(id));
    }

    @PostMapping("/{id}/offline")
    public Result<ResumeTemplateAdminVO> offline(@PathVariable Long id) {
        return Result.ok(templateService.offline(id));
    }

    @PostMapping("/{id}/duplicate")
    public Result<ResumeTemplateAdminVO> duplicate(@PathVariable Long id) {
        return Result.ok(templateService.duplicate(id));
    }

    @DeleteMapping("/{id}")
    public Result<Void> remove(@PathVariable Long id) {
        templateService.remove(id);
        return Result.ok();
    }
}
