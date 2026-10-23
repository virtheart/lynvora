-- 退款与赠送撤销的通知：站内信必发；邮件只在绑定邮箱时发；短信按条计费但坏消息必须送到，只在绑定手机号时发。
INSERT INTO `vh_mail_template` (`id`, `code`, `name`, `subject`, `body`, `variables`)
VALUES (2111500000000000206, 'refund_completed', '退款完成通知', '【Lynvora】{{benefitTitle}}',
        '<p>{{nickname}}，{{benefitTitle}}。</p><p>{{benefitDetail}}</p>'
        '<p>登录 Lynvora，打开「权益中心」即可查看订单与权益记录。</p>',
        'nickname,benefitTitle,benefitDetail')
ON DUPLICATE KEY UPDATE `name`      = VALUES(`name`),
                        `subject`   = VALUES(`subject`),
                        `body`      = VALUES(`body`),
                        `variables` = VALUES(`variables`);

INSERT INTO `vh_mail_template` (`id`, `code`, `name`, `subject`, `body`, `variables`)
VALUES (2111500000000000207, 'benefit_revoked', '权益撤销通知', '【Lynvora】{{benefitTitle}}',
        '<p>{{nickname}}，{{benefitTitle}}。</p><p>{{benefitDetail}}</p>'
        '<p>登录 Lynvora，打开「权益中心」即可查看权益记录。</p>',
        'nickname,benefitTitle,benefitDetail')
ON DUPLICATE KEY UPDATE `name`      = VALUES(`name`),
                        `subject`   = VALUES(`subject`),
                        `body`      = VALUES(`body`),
                        `variables` = VALUES(`variables`);

INSERT INTO `vh_config` (`id`, `cfg_key`, `cfg_value`, `cfg_group`, `label`, `description`, `value_type`, `sort`)
VALUES (2111500000000000325, 'sms.template_code_refund_completed', '', 'sms', '退款完成通知模板',
        '阿里云短信模板，变量：${orderNo}、${amount}；留空或通道未启用则不发短信', 'string', 20)
ON DUPLICATE KEY UPDATE `label`       = VALUES(`label`),
                        `description` = VALUES(`description`),
                        `sort`        = VALUES(`sort`);
