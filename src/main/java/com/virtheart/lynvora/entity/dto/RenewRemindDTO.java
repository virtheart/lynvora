package com.virtheart.lynvora.entity.dto;

/**
 * 到期提醒开关：站内信始终发，已绑定邮箱/手机号时同步邮件、短信；不会自动扣款。
 */
public record RenewRemindDTO(boolean enabled) {

}
