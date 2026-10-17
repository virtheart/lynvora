package com.virtheart.lynvora.entity.vo;

/**
 * 登录成功：一把 token 和它对应的那个人。
 *
 * @param token 放进 Authorization 请求头原样回传，没有 Bearer 前缀
 */
public record LoginVO(String token, UserVO user) {
}
