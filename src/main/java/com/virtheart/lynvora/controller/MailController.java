package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.MailSendTestDTO;
import com.virtheart.lynvora.service.MailService;
import jakarta.validation.Valid;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 发信测试（仅管理员）：改完 SMTP 配置到这儿发一封，不用等业务触发 */
@RestController
@RequestMapping("/mail")
@RequiredArgsConstructor
@SaCheckRole(BuiltInRole.ADMIN_CODE)
public class MailController {

    private final MailService mailService;

    @PostMapping("/send-test")
    public Result<Void> sendTest(@Valid @RequestBody MailSendTestDTO dto) {
        String code = dto.templateCode() == null || dto.templateCode().isBlank() ? "test" : dto.templateCode();
        mailService.send(dto.to(), code, Map.of());
        return Result.ok();
    }
}
