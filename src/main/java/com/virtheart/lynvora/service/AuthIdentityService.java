package com.virtheart.lynvora.service;

import com.virtheart.lynvora.entity.vo.LoginVO;

/**
 * 身份与邮箱两条待定票据的合流：把外部身份绑到「已通过验证码验证的邮箱」所属账号上，
 * 绑完直接登录。这是「邮箱不存在账号 → 扫码绑定现有账号」那条路的落点。
 */
public interface AuthIdentityService {

    /**
     * @param identityPendingTicket 扫码（微信/支付宝）返回的待定身份票据
     * @param emailPendingTicket    邮箱验证码通过后返回的待定邮箱票据
     * @return 绑定完成后的登录态
     * @throws com.virtheart.lynvora.core.exception.BizException 票据过期（401）或邮箱没有对应账号（404）
     */
    LoginVO bindIdentityToEmail(String identityPendingTicket, String emailPendingTicket);

    /**
     * 把外部身份绑到「已通过短信验证码验证的手机号」所属账号上，绑完直接登录。
     * 手机号没有对应账号时 404（身份票据原样放回，改走注册不用重扫）。
     */
    LoginVO bindIdentityToPhone(String identityPendingTicket, String phonePendingTicket);
}
