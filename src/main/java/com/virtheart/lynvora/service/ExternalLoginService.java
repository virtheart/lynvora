package com.virtheart.lynvora.service;

import com.virtheart.lynvora.entity.VhUser;

/**
 * 外部身份（微信 / 支付宝）与账号的认领、绑定、注册。
 *
 * <p>统一闭环的核心规则：
 * <ul>
 *   <li>认得出：身份已绑定某账号 → 直接发票登录，不打扰用户</li>
 *   <li>认不出：绝不静默建号——票据交给前端，由用户选「绑定现有账号」或「注册新账号」</li>
 *   <li>绑定：一个身份只能属于一个账号，一个账号每个渠道也只能绑一个身份；
 *       冲突一律 409 并说明解法，并发由唯一索引兜底</li>
 * </ul>
 */
public interface ExternalLoginService {

    /** 按渠道标识找账号；找不到返回 null（不要在这里建号） */
    VhUser findByIdentity(String provider, String openId);

    /** 给已认出的账号发一次性登录票据（与微信扫码那条路同一个 key 前缀） */
    String issueLoginTicket(Long userId);

    /**
     * 就地登录：建会话、刷新最近登录时间、组装出参。
     * 给「注册即登录」「绑定即登录」这类刚拿到账号的场景用。
     */
    com.virtheart.lynvora.entity.vo.LoginVO loginAs(Long userId);

    /**
     * 把外部身份绑定到指定账号。
     *
     * <p>微信侧头像会转存对象存储；支付宝侧不取头像（userinfo 需要额外产品授权）。
     *
     * @throws com.virtheart.lynvora.core.exception.BizException 409：身份已被别的账号绑定 / 账号已绑过该渠道
     */
    void bindIdentity(Long userId, AuthPendingService.Identity identity);

    /**
     * 用外部身份注册新账号（可同时带上已验证的邮箱）。
     *
     * <p>username 与密码都为空：账号凭邮箱 / 身份登录，username 由用户后续自己一次性设置。
     *
     * @param identity 待绑定身份（票据已被取走，直接传值）
     * @param email    已通过验证码验证的邮箱，可为 null
     * @param nickname 昵称：身份侧昵称优先，否则给兜底名
     * @param inviteCode 推广邀请码，可为 null；无效或自邀由伙伴服务静默忽略
     * @return 新账号
     */
    VhUser registerWithIdentity(AuthPendingService.Identity identity, String email, String nickname,
                                String inviteCode);
}
