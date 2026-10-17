package com.virtheart.lynvora.service;

import com.virtheart.lynvora.entity.vo.LoginVO;
import com.virtheart.lynvora.entity.vo.WechatQrVO;

/**
 * 网站应用微信扫码登录：授权参数签发、回调换取账号、前端凭 ticket 取 token。
 */
public interface WechatLoginService {

    /**
     * 签发一次性 state，返回二维码组件拼授权 URL 要用的参数。
     *
     * @param returnTo 扫码成功后浏览器要回的站内路径，随 state 存在 Redis 里；
     *                 为空时落到 /chat。回调直接把这个路径带在 ticket 前面，前端没有中间页
     */
    WechatQrVO qrCode(String returnTo);

    /**
     * 处理微信带回的 code 与 state：换 unionid、没有账号就注册，最后发一张一次性 ticket。
     *
     * @return 要跳转回的站内相对地址（已带上 ticket），浏览器按回调请求的域名解析
     */
    String authorizeCallback(String code, String state);

    /**
     * 用一次性 ticket 换 token。ticket 读过即失效，失败只能重新扫码。
     */
    LoginVO loginByTicket(String ticket);
}
