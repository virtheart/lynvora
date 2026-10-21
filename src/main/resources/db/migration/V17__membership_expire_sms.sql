-- 会员到期提醒：站内信始终发送；邮件/短信仅在用户已绑定邮箱/手机号时发送。
INSERT INTO `vh_config` (`id`, `cfg_key`, `cfg_value`, `cfg_group`, `label`, `description`, `value_type`, `sort`)
VALUES (2111500000000000322, 'sms.template_code_membership_expire', '', 'sms', '会员到期提醒模板',
        '阿里云短信模板，变量：${planName}、${endTime}、${daysLeft}；留空或通道未启用则不发短信', 'string', 17)
ON DUPLICATE KEY UPDATE `label`       = VALUES(`label`),
                        `description` = VALUES(`description`),
                        `sort`        = VALUES(`sort`);

UPDATE `vh_config`
SET `description` = '会员到期前几天发提醒；站内信始终发送，邮件/短信仅在已绑定邮箱/手机号时发送'
WHERE `cfg_key` = 'membership.renew_remind_days';
