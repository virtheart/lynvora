package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 账号密码登录入参。
 *
 * @param username   账号
 * @param password   明文密码，只在服务端比对散列，不入库不回显
 * @param deviceType 设备类型，取值由前端定（pc/app/mini 这类），服务端不锁集合；原样交给 Sa-Token 记在会话上
 */
public record LoginDTO(
    @NotBlank(message = "不能为空") String username,
    @NotBlank(message = "不能为空") String password,
    @NotBlank(message = "不能为空") String deviceType) {
}
