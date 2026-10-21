-- Agent 额度充值短信：只对真实收款发送；管理员赠送发邮件，但不发短信。
INSERT INTO `vh_config` (`id`, `cfg_key`, `cfg_value`, `cfg_group`, `label`, `description`, `value_type`, `sort`)
VALUES (2111500000000000324, 'sms.template_code_credit_purchased', '', 'sms', 'Agent 额度充值通知模板',
        '阿里云短信模板，变量：${credits}、${balance}；留空或通道未启用则不发短信', 'string', 19)
ON DUPLICATE KEY UPDATE `label`       = VALUES(`label`),
                        `description` = VALUES(`description`),
                        `sort`        = VALUES(`sort`);
