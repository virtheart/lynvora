package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/** 后台「发送测试邮件」：换个邮箱就能验一遍 SMTP 配置是否可用 */
public record MailSendTestDTO(
    @NotBlank(message = "不能为空")
    @Email(message = "邮箱格式不对")
    String to,

    /** 模板码，不传用 test */
    String templateCode) {
}
