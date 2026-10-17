package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.MailTemplateDTO;
import com.virtheart.lynvora.entity.vo.MailTemplateVO;
import com.virtheart.lynvora.service.MailTemplateService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 邮件模板管理（仅管理员） */
@RestController
@RequestMapping("/mail-template")
@RequiredArgsConstructor
@SaCheckRole(BuiltInRole.ADMIN_CODE)
public class MailTemplateController {

    private final MailTemplateService templateService;

    @GetMapping
    public Result<List<MailTemplateVO>> list() {
        return Result.ok(templateService.listTemplates());
    }

    @PostMapping
    public Result<MailTemplateVO> upsert(@Valid @RequestBody MailTemplateDTO dto) {
        return Result.ok(templateService.upsert(dto));
    }

    @PatchMapping("/{id}/status")
    public Result<Void> setStatus(@PathVariable Long id, @RequestParam Integer status) {
        templateService.setStatus(id, status);
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    public Result<Void> remove(@PathVariable Long id) {
        templateService.remove(id);
        return Result.ok();
    }
}
