package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 账号密码登录入参。
 *
 * <p>只有账号与密码两项：设备类型是服务端给会话打的标记（web/app 这类），
 * 不该由客户端声明——客户端报了也没人校验，反而等于让调用方决定自己的会话归属。
 * Sa-Token 需要的 device 在 AuthServiceImpl 里按固定值给。
 *
 * @param username 账号
 * @param password 明文密码，只在服务端比对散列，不入库不回显
 */
public record LoginDTO(
    @NotBlank(message = "不能为空") String username,
    @NotBlank(message = "不能为空") String password) {
}
