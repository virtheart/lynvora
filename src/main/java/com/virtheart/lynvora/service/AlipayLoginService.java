package com.virtheart.lynvora.service;

/**
 * 支付宝扫码登录（网站应用，OAuth2 授权码模式）。
 *
 * <p>复用支付宝支付那套应用凭据（vh_pay_channel 的 alipay 参数：app_id / private_key /
 * alipay_public_key / gateway），登录回调地址单独用 {@code login_redirect_uri} 配置。
 * 用户身份认 {@code user_id}（2088 开头，同一主体下稳定）。
 *
 * <p>闭环与微信一致：认得出账号发票登录；认不出把身份暂存成待定票据，
 * 由用户选「绑定现有账号」或「注册新账号」，绝不静默建号。
 */
public interface AlipayLoginService {

    /**
     * 拼授权跳转地址（浏览器 302 过去）。
     *
     * @param returnTo 登录完成后要回的站内路径，存进 state 防篡改
     */
    String authorizeUrl(String returnTo);

    /**
     * 授权回调：auth_code 换 user_id → 认人。
     *
     * @return 浏览器要被 302 去的站内地址，带 ticket（认出）或 pending_ticket（认不出）
     */
    String handleCallback(String authCode, String state);

    /** 登录是否可用：支付凭据齐 + 配了登录回调地址 */
    boolean available();
}
