-- V6 扫码入口：小程序二维码与 App 版本管理。
--
-- vh_app_entry 是单行设置表（id 恒为 1）：首页「扫码」模块用的小程序码图片引用 + iOS 商店地址。
-- 小程序码图片本身在对象存储（vh_file），这里只存文件编号——与头像同一约定：
-- 文件列只存对象引用，出参时现签链接，过期重新取。
--
-- vh_app_version 是安卓 APK 版本台账：APK 字节在对象存储，行里存文件编号与元数据快照。
-- status=1 同时至多一行（启用即当前版），换版与下线都不删历史——
-- 用户拿着旧包回来比对版本号时，账还在。
-- version_code 是构建号，全局唯一且不复用（与应用市场一致），唯一索引兜住重复上传。

CREATE TABLE `vh_app_entry`
(
    `id`                     bigint       NOT NULL COMMENT '固定单行，值恒为 1',
    `miniprogram_qr_file_id` bigint       DEFAULT NULL COMMENT '微信小程序码的 vh_file 编号；NULL=未上传',
    `douyin_qr_file_id`      bigint       DEFAULT NULL COMMENT '抖音小程序码的 vh_file 编号；NULL=未上传',
    `ios_store_url`          varchar(512) DEFAULT NULL COMMENT 'iOS App Store 链接；扫码落地页给 iPhone 用户用，不参与版本管理',
    `create_time`            datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`            datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='扫码入口设置（单行）';

INSERT INTO `vh_app_entry` (`id`, `miniprogram_qr_file_id`, `ios_store_url`) VALUES (1, NULL, NULL);

CREATE TABLE `vh_app_version`
(
    `id`             bigint    NOT NULL COMMENT 'ID',
    `version_name`   varchar(32)  NOT NULL COMMENT '版本号，如 1.2.0',
    `version_code`   int       NOT NULL COMMENT '内部版本号，越大越新；全局唯一，不复用',
    `apk_file_id`    bigint    NOT NULL COMMENT 'APK 的 vh_file 编号；删除版本连带删对象',
    `apk_file_name`  varchar(255) NOT NULL COMMENT '上传时的文件名，仅用于展示',
    `apk_file_size`  bigint    NOT NULL COMMENT 'APK 大小（字节），上传那一刻的快照',
    `release_notes`  text      COMMENT '更新说明，下载落地页展示',
    `status`         tinyint   NOT NULL DEFAULT '1' COMMENT '状态：1启用 0下线；同时至多一个启用',
    `create_time`    datetime  NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`    datetime  NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`        tinyint   NOT NULL DEFAULT '0' COMMENT '逻辑删除：0正常 1已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_vh_app_version_code` (`version_code`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='App 版本台账（安卓）';
