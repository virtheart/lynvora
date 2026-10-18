package com.virtheart.lynvora.service;

import java.time.Duration;

/**
 * 登录流程的「待定票据」存取（Redis，读走即删）。
 *
 * <p>统一身份登录闭环：微信 / 支付宝授权回来，认得出账号就直接发票登录；
 * 认不出**不再静默建号**，而是把身份暂存成一张待定票据交给前端，
 * 由用户决定「绑定现有账号」还是「注册新账号」。邮箱验证码那路同理：
 * 邮箱认不出账号时把邮箱暂存成待定票据。
 *
 * <p>票据一次有效、十分钟过期：它要么换来一次登录，要么换来一次绑定，不能反复用。
 */
public interface AuthPendingService {

    String PROVIDER_WECHAT = "wechat";
    String PROVIDER_ALIPAY = "alipay";

    /** 暂存一个外部身份，返回一次性票据 */
    String putIdentity(Identity identity);

    /** 取走票据对应的身份；票据无效或已过期返回 null */
    Identity takeIdentity(String ticket);

    /** 暂存一个已通过验证码验证的邮箱，返回一次性票据 */
    String putEmail(String email);

    /** 取走票据对应的邮箱；票据无效或已过期返回 null */
    String takeEmail(String ticket);

    /** 暂存一个已通过验证码验证的手机号，返回一次性票据 */
    String putPhone(String phone);

    /** 取走票据对应的手机号；票据无效或已过期返回 null */
    String takePhone(String ticket);

    Duration TTL = Duration.ofMinutes(10);

    /**
     * 待绑定的外部身份。
     *
     * @param provider  wechat / alipay
     * @param openId    微信 unionid 或支付宝 user_id（都是同主体下稳定的标识）
     * @param nickname  渠道侧昵称，可能为 null
     * @param avatarUrl 渠道侧头像 URL，可能为 null（微信建号时转存对象存储）
     */
    record Identity(String provider, String openId, String nickname, String avatarUrl) {
    }
}
