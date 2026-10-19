package com.virtheart.lynvora.entity.vo;

/**
 * 首页「扫码」模块与 /download 落地页共用的公开出参。
 *
 * <p>小程序码是后台上传的图片（微信、抖音各一张，现签链接）；App 下载码由前端生成
 * （编码 /download 落地页地址），落地页再按 iOS / 安卓分流——iPhone 走
 * {@code iosStoreUrl} 去应用商店，安卓拿 {@code android} 的当前版本下载。
 *
 * <p>没有的内容给 null 而不是给占位链接：前端按 null 显示「暂未上传 / 暂未上架」，
 * 比给一个打不开的链接诚实。
 */
public record AppEntryVO(String miniprogramQrUrl, String douyinQrUrl, String iosStoreUrl,
                         AppDownloadVO android) {
}
