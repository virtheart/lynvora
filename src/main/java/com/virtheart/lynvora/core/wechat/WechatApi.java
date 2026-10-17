package com.virtheart.lynvora.core.wechat;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

/**
 * 微信开放平台的授权接口，声明式 HTTP Interface。
 *
 * <p>微信失败也回 HTTP 200 加一个 errcode，所以两个返回类型都带 errcode，调用方按它分支而不是抓异常。
 * unionid 只在应用已绑定到开放平台主体时才出现，缺它就没有认人的依据。
 */
@HttpExchange
public interface WechatApi {

    @GetExchange("/sns/oauth2/access_token")
    AccessToken accessToken(@RequestParam("appid") String appid,
                            @RequestParam("secret") String secret,
                            @RequestParam("code") String code,
                            @RequestParam("grant_type") String grantType);

    @GetExchange("/sns/userinfo")
    UserProfile userProfile(@RequestParam("access_token") String accessToken,
                            @RequestParam("openid") String openid,
                            @RequestParam("lang") String lang);

    /**
     * 用授权码换到的网页授权凭据。
     *
     * <p>字段一律用包装类型：微信出错时只回 errcode 与 errmsg，其余键根本不存在，用 {@code long} 会让
     * 反序列化当场失败（实测过），包装类型才能把"没这个字段"读成 null。
     */
    record AccessToken(@JsonProperty("errcode") Integer errCode,
                       @JsonProperty("errmsg") String errorMessage,
                       @JsonProperty("access_token") String accessToken,
                       @JsonProperty("expires_in") Long expiresIn,
                       @JsonProperty("refresh_token") String refreshToken,
                       @JsonProperty("openid") String openId,
                       @JsonProperty("scope") String scope,
                       @JsonProperty("unionid") String unionId) {
    }

    /**
     * 昵称与头像。取不到不挡登录，调用方兜默认昵称。
     */
    record UserProfile(@JsonProperty("errcode") Integer errCode,
                       @JsonProperty("errmsg") String errorMessage,
                       @JsonProperty("openid") String openId,
                       @JsonProperty("nickname") String nickname,
                       @JsonProperty("headimgurl") String avatarUrl,
                       @JsonProperty("unionid") String unionId) {
    }
}
