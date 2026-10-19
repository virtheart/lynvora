package com.virtheart.lynvora.entity.vo;

/**
 * 下载落地页用的当前安卓版本：版本元数据 + 一条可直接下载的带签名链接。
 *
 * <p>签名链接现签现给（1 天有效），过期随页面重新打开自然续——不把链接当持久数据存。
 */
public record AppDownloadVO(String versionName, Integer versionCode, String releaseNotes,
                            Long fileSize, String downloadUrl) {
}
