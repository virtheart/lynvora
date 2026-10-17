package com.virtheart.lynvora.core.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 网站应用微信登录的配置。
 *
 * <p>只留三项部署变量（{@code lynvora.wechat.*}）：AppID、AppSecret、授权回调地址。
 * 微信 API 域名、票据时效、回跳落点都是事实或前端行为，写在代码常量里，不占部署参数。
 *
 * <p>凭据全部来自环境变量，镜像里不写死：AppID 与 AppSecret 是凭据，构建产物会进镜像仓库，
 * 烘进去等于把密钥推给所有能拉镜像的地方。
 *
 * <p>{@link #redirectUri} 的域名必须与开放平台后台登记的「授权回调域」一致，否则微信在
 * 出二维码那一步就报 redirect_uri 参数错误。它形如 {@code https://<前端域名>/api/auth/wechat/callback}：
 * {@code /api} 由前端的 rewrites 代理回本服务，微信只比对域名，路径不参与。
 */
@Data
@Component
@ConfigurationProperties(prefix = "lynvora.wechat")
public class WechatProperties {

    /** 开放平台「网站应用」的 AppID。公众号与小程序的 AppID 换不到这个 code，不能混用 */
    private String appid;

    /** 网站应用 AppSecret，只用于服务端换 token，绝不下发给浏览器 */
    private String secret;

    /** 授权回调地址，形如 https://<前端域名>/api/auth/wechat/callback */
    private String redirectUri;

    /**
     * 配置是否齐到可以发起扫码登录。
     *
     * <p>缺凭据时接口给出明确原因，而不是拿 null 去拼一个必然失败的授权 URL。
     */
    public boolean configured() {
        return notBlank(appid) && notBlank(secret) && notBlank(redirectUri);
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
