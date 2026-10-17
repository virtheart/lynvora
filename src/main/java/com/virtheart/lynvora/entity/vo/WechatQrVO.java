package com.virtheart.lynvora.entity.vo;

/**
 * 微信二维码组件拼授权 URL 要用的四项加 state。
 *
 * <p>AppSecret 不在这里，它只在服务端换 token 那一步出现。
 */
public record WechatQrVO(String appid, String scope, String redirectUri, String state, int expiresIn) {
}
