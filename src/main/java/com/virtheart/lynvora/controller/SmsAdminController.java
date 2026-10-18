package com.virtheart.lynvora.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.virtheart.lynvora.core.security.BuiltInRole;
import com.virtheart.lynvora.core.web.PageResult;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.VhSmsBlacklist;
import com.virtheart.lynvora.entity.VhSmsLog;
import com.virtheart.lynvora.service.SmsService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 短信风控后台：发送记录查询 + 黑名单管理（仅管理员）。
 *
 * <p>黑名单记录管理员可手动拉黑、手动解除——用户联系客服申诉时在这里操作。
 */
@RestController
@RequestMapping("/sms")
@RequiredArgsConstructor
@SaCheckRole(BuiltInRole.ADMIN_CODE)
public class SmsAdminController {

    private final SmsService smsService;

    /** 发送记录分页。phone 精确匹配，可按手机号查发送历史 */
    @GetMapping("/log")
    public Result<PageResult<VhSmsLog>> logs(@RequestParam(defaultValue = "1") long pageNum,
                                             @RequestParam(defaultValue = "20") long pageSize,
                                             @RequestParam(required = false) String phone) {
        return Result.ok(smsService.pageLogs(phone, pageNum, pageSize));
    }

    /** 黑名单分页 */
    @GetMapping("/blacklist")
    public Result<PageResult<VhSmsBlacklist>> blacklist(@RequestParam(defaultValue = "1") long pageNum,
                                                        @RequestParam(defaultValue = "20") long pageSize) {
        return Result.ok(smsService.pageBlacklist(pageNum, pageSize));
    }

    /** 手动拉黑（phone / ip），hours 为拉黑时长 */
    @PostMapping("/blacklist")
    public Result<Void> addBlacklist(@RequestBody BlacklistDTO dto) {
        smsService.blacklist(dto.targetType(), dto.target(), dto.reason(), dto.hours());
        return Result.ok();
    }

    /** 手动解除黑名单 */
    @DeleteMapping("/blacklist/{id}")
    public Result<Void> removeBlacklist(@PathVariable Long id) {
        smsService.removeFromBlacklist(id);
        return Result.ok();
    }

    public record BlacklistDTO(String targetType, String target, String reason, int hours) {
    }
}
