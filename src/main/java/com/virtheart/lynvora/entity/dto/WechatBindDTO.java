package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 给账号绑定微信。
 *
 * <p>只收已经取到的 unionid：用户自助绑定会先走微信授权换 unionid（后续接），
 * 运维修复时由调用方把 unionid 传进来。一个微信只能属于一个账号，由服务层校验。
 */
public record WechatBindDTO(
    @NotBlank(message = "不能为空")
    @Size(max = 64, message = "最长 64 个字符")
    String unionId) {
}
