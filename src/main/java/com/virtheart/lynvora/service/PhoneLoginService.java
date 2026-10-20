package com.virtheart.lynvora.service;

import com.virtheart.lynvora.entity.vo.LoginVO;

/**
 * 手机号短信验证码登录。闭环与邮箱一致：认得出账号直接登录；
 * 认不出把手机号暂存成待定票据，由用户选「绑定现有账号」或「注册新账号」。
 */
public interface PhoneLoginService {

    /** 发送登录/绑定验证码（场景由调用方定，风控与模板在 SmsService） */
    void sendCode(String phone, String scene, String ip, Long userId);

    /**
     * 验证码登录。
     *
     * @return 账号存在 → login 非空；不存在 → pendingTicket 非空
     */
    LoginOutcome login(String phone, String code, String ip);

    /** 用已验证的手机号注册新账号并登录；inviteCode 可为 null，无效不外抛 */
    LoginVO register(String pendingTicket, String nickname, String inviteCode);

    /** 仅验证手机号（不登录），给绑定流程签发待定票据 */
    String verifyOnly(String phone, String code, String ip);

    /** 登录结果：两条路二选一 */
    record LoginOutcome(LoginVO login, String pendingTicket) {
    }
}
