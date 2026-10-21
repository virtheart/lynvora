-- 到期提醒只发站内信与邮件，不备单、不自动扣款；字段改名以免继续暗示自动续费。
ALTER TABLE `vh_membership`
  CHANGE COLUMN `auto_renew` `renew_remind` tinyint NOT NULL DEFAULT '0' COMMENT '到期提醒：1开启 0关闭；只提醒，不自动扣款';

ALTER TABLE `vh_order`
  CHANGE COLUMN `auto_renew` `renew_remind` tinyint NOT NULL DEFAULT '0' COMMENT '会员订单：下单时选择的到期提醒';

UPDATE `vh_config`
SET `label`       = '到期提醒提前天数',
    `description` = '会员到期前几天发提醒；只发站内信与邮件，不会自动扣款'
WHERE `cfg_key` = 'membership.renew_remind_days';

UPDATE `vh_mail_template`
SET `subject`   = '【Lynvora】会员将在 {{daysLeft}} 天后到期',
    `body`      = '<p>{{nickname}}，你的 Lynvora 会员（{{planName}}）将于 {{endTime}} 到期。</p>'
                  '<p>到期后功能会回到免费版。续费请登录 Lynvora 打开「权益中心」手动支付，不会自动扣款。</p>',
    `variables` = 'nickname,planName,endTime,daysLeft'
WHERE `code` = 'renewal_reminder';

INSERT INTO `vh_mail_template` (`id`, `code`, `name`, `subject`, `body`, `variables`)
VALUES (2111500000000000205, 'benefit_granted', '权益到账通知', '【Lynvora】{{benefitTitle}}',
        '<p>{{nickname}}，{{benefitTitle}}。</p><p>{{benefitDetail}}</p>'
        '<p>登录 Lynvora，打开「权益中心」即可查看。</p>',
        'nickname,benefitTitle,benefitDetail');
