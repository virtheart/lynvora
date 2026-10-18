package com.virtheart.lynvora.entity.vo;

/**
 * 邮箱验证码登录的出参：两条路二选一。
 *
 * @param login         账号存在时非空，直接拿到登录态
 * @param pendingTicket 账号不存在时非空，前端据此弹「绑定现有账号 / 注册新账号」
 */
public record EmailLoginVO(LoginVO login, String pendingTicket) {
}
