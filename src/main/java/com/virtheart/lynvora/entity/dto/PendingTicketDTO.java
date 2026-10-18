package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 待定票据入参：绑定邮箱 / 绑定外部身份共用的信封。
 *
 * <p>票据是服务端签发的一次性凭据，凭它操作比让客户端直接传邮箱 / unionid 安全——
 * 后者等于允许任何人声明"这个邮箱/微信是我的"。
 */
public record PendingTicketDTO(@NotBlank(message = "不能为空") String pendingTicket) {
}
