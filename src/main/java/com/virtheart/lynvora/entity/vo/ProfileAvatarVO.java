package com.virtheart.lynvora.entity.vo;

/**
 * 个人照片上传结果。
 *
 * @param url 可直接渲染的签名链接，有效期一天；前端只拿来显示，不要持久化
 */
public record ProfileAvatarVO(String url) {
}
