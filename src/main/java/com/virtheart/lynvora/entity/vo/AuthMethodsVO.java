package com.virtheart.lynvora.entity.vo;

/**
 * 登录方式开关（登录页渲染 tab 的唯一依据）。每个开关都在后台「系统配置 → auth」组。
 *
 * <p>wechat/alipay 是组合条件：开关 + 应用配置都齐才展示——开关开了但没配应用，
 * 展示出来也是必然失败，不如不展示。
 */
public record AuthMethodsVO(boolean wechat, boolean alipay, boolean emailCode,
                            boolean phoneCode, boolean password) {
}
