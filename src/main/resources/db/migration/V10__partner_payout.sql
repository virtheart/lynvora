-- V10 推广佣金提现台账。
--
-- 佣金流水（vh_partner_commission）只记「赚了多少」，这张表记「提了多少、打没打出去」：
-- 伙伴发起提现 -> pending；运营转账后 -> paid；打不出去 -> rejected（金额退回可提现余额）。
--
-- 可提现余额 = 已结算佣金合计 - 本表 pending/paid 合计。不存冗余余额列：
-- 余额是流水算出来的，存一份就要在退款冲正、结算、提现三处同步，迟早对不上。
--
-- account_no 是打款账号，属于敏感信息：接口只对本人与管理员下发，后台列表脱敏。

CREATE TABLE `vh_partner_payout`
(
    `id`             bigint         NOT NULL COMMENT 'ID',
    `payout_no`      varchar(32)    NOT NULL COMMENT '提现单号，系统生成',
    `partner_id`     bigint         NOT NULL COMMENT '伙伴的用户ID',
    `amount`         decimal(10, 2) NOT NULL COMMENT '提现金额（元）',
    `account_type`   varchar(16)    NOT NULL COMMENT '收款方式：alipay / wechat / bank',
    `account_name`   varchar(64)    NOT NULL COMMENT '收款人姓名',
    `account_no`     varchar(128)   NOT NULL COMMENT '收款账号（支付宝账号 / 微信号 / 银行卡号）',
    `status`         varchar(16)    NOT NULL DEFAULT 'pending' COMMENT 'pending 待打款 / paid 已打款 / rejected 已驳回',
    `reject_reason`  varchar(255)            DEFAULT NULL COMMENT '驳回原因',
    `operator_id`    bigint                  DEFAULT NULL COMMENT '处理该笔提现的后台账号ID',
    `paid_time`      datetime                DEFAULT NULL COMMENT '打款完成时间',
    `request_note`   varchar(255)            DEFAULT NULL COMMENT '伙伴备注',
    `create_time`    datetime       NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`    datetime       NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_vh_partner_payout_no` (`payout_no`),
    KEY `idx_vh_partner_payout_partner` (`partner_id`, `status`, `create_time`),
    KEY `idx_vh_partner_payout_status` (`status`, `create_time`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='推广佣金提现台账：申请、打款、驳回全留痕';
