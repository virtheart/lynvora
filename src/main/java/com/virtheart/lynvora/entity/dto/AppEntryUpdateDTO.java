package com.virtheart.lynvora.entity.dto;

import jakarta.validation.constraints.Pattern;

/**
 * 扫码入口设置更新。一期只有 iOS 商店地址一项可改——小程序码走图片上传接口，
 * 安卓版本在版本管理里维护，都不经过这个 DTO。
 */
public record AppEntryUpdateDTO(

    /**
     * iOS App Store 链接。空串 = 清空（落地页提示审核中）；
     * 必须是 http(s)，应用商店的链接形如 https://apps.apple.com/cn/app/...
     */
    @Pattern(regexp = "^$|https?://\\S+", message = "必须是 http(s) 链接")
    String iosStoreUrl) {
}
