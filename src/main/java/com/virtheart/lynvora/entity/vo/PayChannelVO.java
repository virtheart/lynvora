package com.virtheart.lynvora.entity.vo;

/**
 * 可用支付渠道出参。
 *
 * @param channel alipay / wechat
 * @param label   展示名（支付宝 / 微信支付）
 * @param hint    一句说明，如「跳转支付宝收银台」/「微信内扫码支付」
 * @param enabled 后台是否启用；列表只回启用的，这个字段主要给前端兜底判断
 */
public record PayChannelVO(String channel, String label, String hint, boolean enabled) {
}
