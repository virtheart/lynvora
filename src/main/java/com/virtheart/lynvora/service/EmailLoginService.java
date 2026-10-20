package com.virtheart.lynvora.service;

import com.virtheart.lynvora.entity.vo.LoginVO;

/**
 * 邮箱验证码登录。
 *
 * <p>闭环：验证码验证通过后，邮箱认得出账号直接登录；认不出把邮箱暂存成待定票据，
 * 前端给「绑定现有账号（扫码登录后绑）」或「注册新账号」两条路，不静默建号。
 */
public interface EmailLoginService {

    /**
     * 发送验证码。同一邮箱 60 秒一条、每天 20 条；发信通道关闭时给明确提示。
     */
    void sendCode(String email);

    /**
     * 验证码登录。验证码 10 分钟有效，连续错 5 次作废。
     *
     * @return 账号存在 → {@code login} 非空；不存在 → {@code pendingTicket} 非空
     */
    LoginOutcome login(String email, String code);

    /**
     * 用已验证的邮箱注册新账号并登录。username 与密码为空，
     * username 由用户在个人中心一次性设置。
     *
     * @param inviteCode 推广邀请码，可为 null；无效或自邀由伙伴服务静默忽略，不影响注册
     */
    LoginVO register(String pendingTicket, String nickname, String inviteCode);

    /**
     * 仅验证邮箱，不登录：给「绑定邮箱到已有账号」的流程签发待定票据用。
     * 与 {@link #login} 同一套验证码校验与防爆破，只是验证通过后不发会话。
     */
    String verifyOnly(String email, String code);

    /** 登录结果：两条路二选一 */
    record LoginOutcome(LoginVO login, String pendingTicket) {
    }
}
