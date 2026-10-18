package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhUser;
import java.util.Date;
import java.util.List;

/**
 * 登录出参里的账号本体，前端按这个形状渲染"我是谁"。
 *
 * <p>不含 password：库那一列是 BCrypt 散列，散列外泄就等于把离线爆破的原料交出去。
 *
 * <p>也不含 {@code wxUnionid} 原文：后台只需要知道"绑没绑"，把标识符下发出去
 * 只会多一个可以被别人拿去撞绑定/做用户画像的字段。
 *
 * @param id         用户ID。主键是 19 位雪花，出参由全局 Jackson 统一转成字符串，前端拿去当字符串用
 * @param avatarUrl  头像的可直接渲染链接。库里 {@code avatar} 存的是对象名，链接是出参时现算的，
 *                   所以这个值有时效，前端不要把它当持久数据缓存
 * @param wechatBound 是否已绑定微信（{@code wx_unionid} 非空），后台用户管理用它显示「已绑定」
 */
public record UserVO(Long id, String username, String nickname, String avatarUrl, String email, String phone,
                     boolean wechatBound, boolean alipayBound, Integer status, List<String> roles,
                     Date lastLoginTime, Date createTime, Date updateTime) {

    public static UserVO of(VhUser user, List<String> roles, String avatarUrl) {
        String unionId = user.getWxUnionid();
        String alipayId = user.getAlipayUserId();
        return new UserVO(user.getId(), user.getUsername(), user.getNickname(), avatarUrl, user.getEmail(),
            user.getPhone(), unionId != null && !unionId.isBlank(),
            alipayId != null && !alipayId.isBlank(), user.getStatus(), roles,
            user.getLastLoginTime(), user.getCreateTime(), user.getUpdateTime());
    }
}
