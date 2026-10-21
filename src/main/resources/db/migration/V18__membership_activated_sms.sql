-- 会员开通短信：只对真实收款的开通发送；管理员赠送发邮件，但不发短信。
INSERT INTO `vh_config` (`id`, `cfg_key`, `cfg_value`, `cfg_group`, `label`, `description`, `value_type`, `sort`)
VALUES (2111500000000000323, 'sms.template_code_membership_activated', '', 'sms', '会员开通通知模板',
        '阿里云短信模板，变量：${planName}、${endTime}；留空或通道未启用则不发短信', 'string', 18)
ON DUPLICATE KEY UPDATE `label`       = VALUES(`label`),
                        `description` = VALUES(`description`),
                        `sort`        = VALUES(`sort`);
