package com.virtheart.lynvora.entity.vo;

/**
 * 403 时的附加信息：{@code reason} 决定前端弹升级卡还是续费提示，
 * {@code quota} 给出当前已用/上限，免得再查一遍。
 */
public record ResumeAccessVO(String reason, ResumeQuotaVO quota) {
}
