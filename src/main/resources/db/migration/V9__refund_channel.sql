-- V9 退款接渠道：退款单补渠道状态与失败原因。
--
-- 之前退款是「人工确认制」，只记系统内的申请。接入支付宝/微信自动退款后，
-- 发起退款会真实调用渠道，结果分三种：成功、处理中（微信异步）、失败。
-- 失败要留下渠道返回的原因，运营才能判断是余额不足、订单不可退还是参数问题。
--
-- channel_status 存渠道原样状态：支付宝 SUCCESS / 微信 SUCCESS、PROCESSING、CLOSED、ABNORMAL；
-- error_msg 只存渠道给的可读原因（不含密钥与签名报文）。
-- status 增加 failed：失败后订单回到 paid，允许换方式重新发起。

ALTER TABLE `vh_order_refund`
    ADD COLUMN `channel_status` varchar(16)  DEFAULT NULL COMMENT '渠道退款状态：SUCCESS/PROCESSING/CLOSED/ABNORMAL' AFTER `status`,
    ADD COLUMN `channel_refund_id` varchar(64) DEFAULT NULL COMMENT '渠道退款单号：微信 refund_id，支付宝为空' AFTER `channel_status`,
    ADD COLUMN `error_msg`      varchar(255) DEFAULT NULL COMMENT '渠道返回的失败原因（不含签名报文）' AFTER `channel_refund_id`,
    ADD COLUMN `attempts`       int          NOT NULL DEFAULT '1' COMMENT '发起渠道退款的次数' AFTER `error_msg`,
    ADD COLUMN `channel_time`   datetime     DEFAULT NULL COMMENT '渠道状态最近一次同步时间' AFTER `attempts`,
    ADD KEY `idx_vh_order_refund_channel` (`channel_refund_id`);
