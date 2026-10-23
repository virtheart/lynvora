ALTER TABLE `vh_user_profile`
    ADD COLUMN `wechat_id` varchar(64) DEFAULT NULL COMMENT '微信号' AFTER `email`,
    ADD COLUMN `qq` varchar(32) DEFAULT NULL COMMENT 'QQ号' AFTER `wechat_id`;
