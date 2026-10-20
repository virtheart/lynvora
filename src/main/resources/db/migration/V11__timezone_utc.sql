-- V11 时区归一：数据库统一存 UTC，业务展示固定 Asia/Shanghai。
--
-- 背景：此前 JDBC 用 connectionTimeZone=LOCAL，而库服务器是 UTC、JVM 是北京时间，
-- 造成两类数据混在一起：
--   1) 由数据库默认值写入的 create_time / update_time —— 存的是 UTC（正确）；
--   2) 由 Java `new Date()` 写入的列 —— 驱动按 JVM 时区当成北京时间写进去，存的是 +08 的墙上时间。
-- 应用改为 connectionTimeZone=UTC 之后，第 2 类会被再当成 UTC 读，显示成 8 小时之后。
--
-- 这里只修正「由 Java 写入」的那几列（-8h），默认值列本来就是 UTC，不能动。
-- 本迁移是一次性的：执行后所有 DATETIME 都是 UTC，后续由驱动统一转换。

UPDATE `vh_user`
SET `last_login_time` = DATE_SUB(`last_login_time`, INTERVAL 8 HOUR)
WHERE `last_login_time` IS NOT NULL;

UPDATE `vh_user`
SET `delete_at` = DATE_SUB(`delete_at`, INTERVAL 8 HOUR)
WHERE `delete_at` IS NOT NULL;

-- 站内信的 create_time 由 NotificationServiceImpl 显式赋值，不是库默认值
UPDATE `vh_notification`
SET `create_time` = DATE_SUB(`create_time`, INTERVAL 8 HOUR);

UPDATE `vh_membership`
SET `start_time` = DATE_SUB(`start_time`, INTERVAL 8 HOUR),
    `end_time`   = DATE_SUB(`end_time`, INTERVAL 8 HOUR);

UPDATE `vh_order`
SET `paid_at` = DATE_SUB(`paid_at`, INTERVAL 8 HOUR)
WHERE `paid_at` IS NOT NULL;

UPDATE `vh_order`
SET `refund_at` = DATE_SUB(`refund_at`, INTERVAL 8 HOUR)
WHERE `refund_at` IS NOT NULL;

UPDATE `vh_order_refund`
SET `finish_time` = DATE_SUB(`finish_time`, INTERVAL 8 HOUR)
WHERE `finish_time` IS NOT NULL;

UPDATE `vh_partner_commission`
SET `settle_time` = DATE_SUB(`settle_time`, INTERVAL 8 HOUR)
WHERE `settle_time` IS NOT NULL;
