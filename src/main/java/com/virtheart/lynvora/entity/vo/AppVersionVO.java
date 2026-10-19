package com.virtheart.lynvora.entity.vo;

import com.virtheart.lynvora.entity.VhAppVersion;

/**
 * 后台版本列表出参。APK 文件名与大小是上传那一刻的快照，不需要再去对象存储问一遍。
 */
public record AppVersionVO(Long id, String versionName, Integer versionCode,
                           String apkFileName, Long apkFileSize, String releaseNotes,
                           Integer status, String createTime) {

    public static AppVersionVO of(VhAppVersion row) {
        return new AppVersionVO(row.getId(), row.getVersionName(), row.getVersionCode(),
            row.getApkFileName(), row.getApkFileSize(), row.getReleaseNotes(),
            row.getStatus(), String.valueOf(row.getCreateTime()));
    }
}
