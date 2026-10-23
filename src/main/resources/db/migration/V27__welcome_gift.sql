-- V27 新用户赠送：会员与额度两个独立开关合并到「新人赠送」分组。
-- 会员赠送按天/小时开一段有效期，不属于任何套餐，plan_id 因此放开可空。
ALTER TABLE `vh_membership`
    MODIFY COLUMN `plan_id` bigint NULL COMMENT '套餐ID；注册赠送的会员不属于任何套餐，为 NULL';

UPDATE `vh_config`
SET `cfg_key`     = 'gift.credit_enabled',
    `cfg_group`   = 'gift',
    `label`       = '注册赠送额度',
    `sort`        = 4
WHERE `cfg_key` = 'credit.welcome_enabled';

UPDATE `vh_config`
SET `cfg_key`     = 'gift.credit_amount',
    `cfg_group`   = 'gift',
    `label`       = '额度赠送数量',
    `sort`        = 5
WHERE `cfg_key` = 'credit.welcome_amount';

INSERT INTO `vh_config` (`id`, `cfg_key`, `cfg_value`, `cfg_group`, `label`, `description`, `value_type`, `sort`)
VALUES (2112941174942609409, 'gift.membership_enabled', '0', 'gift', '注册赠送会员',
        '开启后，新注册账号自动获得会员；只影响之后注册的账号', 'boolean', 1),
       (2112941174942609410, 'gift.membership_duration', '3', 'gift', '会员赠送时长',
        '按下一项的单位填写；例如 3 天、24 小时', 'number', 2),
       (2112941174942609411, 'gift.membership_unit', 'day', 'gift', '会员时长单位',
        'day = 天，hour = 小时', 'string', 3);
