package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 微信扫码回调换来的一次性凭据。
 *
 * @param ticket 一次性票据，一次有效，失败只能重新扫码
 */
public record WechatTicketDTO(
    @NotBlank(message = "不能为空") String ticket) {
}
