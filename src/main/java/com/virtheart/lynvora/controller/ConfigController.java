package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.dto.ConfigUpdateDTO;
import com.virtheart.lynvora.entity.vo.ConfigItemVO;
import com.virtheart.lynvora.service.ConfigService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 系统配置（仅管理员）。
 *
 * <p>里面是 SMTP 密码、以后的支付密钥，所以没有任何公开读接口——
 * 连「配置键列表」都不给匿名，键名本身就暴露了系统接了什么。
 */
@RestController
@RequestMapping("/config")
@RequiredArgsConstructor
@SaCheckRole(BuiltInRole.ADMIN_CODE)
public class ConfigController {

    private final ConfigService configService;

    @GetMapping
    public Result<List<ConfigItemVO>> list() {
        return Result.ok(configService.listAll());
    }

    @PutMapping
    public Result<Void> update(@Valid @RequestBody List<ConfigUpdateDTO> items) {
        configService.updateBatch(items);
        return Result.ok();
    }
}
