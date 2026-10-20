-- V8 订单运营：退款字段与退款单。
--
-- 退款第一期走「人工确认」：后台发起 -> 运营在支付宝/微信商户后台完成原路退款 ->
-- 回系统确认。发起与确认拆开，渠道 API 失败或异步通知丢失都不会出现「系统说退了、钱没退」。
-- 第二期接渠道退款 API 时只替换确认动作的实现，状态机不变。
--
-- 订单原始金额不动：退款金额单独一列，审计才看得出来「收了多少、退了多少」。

ALTER TABLE `vh_order`
    ADD COLUMN `refund_amount`   decimal(10, 2) DEFAULT NULL COMMENT '退款金额，仅退款单有值' AFTER `paid_at`,
    ADD COLUMN `refund_reason`   varchar(255)   DEFAULT NULL COMMENT '退款原因' AFTER `refund_amount`,
    ADD COLUMN `refund_at`       datetime       DEFAULT NULL COMMENT '退款完成时间' AFTER `refund_reason`,
    ADD COLUMN `refund_operator` bigint         DEFAULT NULL COMMENT '确认退款的后台账号ID' AFTER `refund_at`,
    ADD KEY `idx_vh_order_status` (`status`, `create_time`),
    ADD KEY `idx_vh_order_paid` (`paid_at`);

CREATE TABLE `vh_order_refund`
(
    `id`                  bigint         NOT NULL COMMENT 'ID',
    `refund_no`           varchar(32)    NOT NULL COMMENT '退款单号，系统生成',
    `order_no`            varchar(32)    NOT NULL COMMENT '原订单号',
    `user_id`             bigint         NOT NULL COMMENT '下单人',
    `amount`              decimal(10, 2) NOT NULL COMMENT '退款金额（元），当前仅支持全额',
    `reason`              varchar(255)   NOT NULL COMMENT '退款原因',
    `status`              varchar(16)    NOT NULL DEFAULT 'processing' COMMENT 'processing 处理中 / success 已退款 / cancelled 已撤销',
    `request_operator_id` bigint         NOT NULL COMMENT '发起退款的后台账号ID',
    `confirm_operator_id` bigint                  DEFAULT NULL COMMENT '确认退款的后台账号ID',
    `channel_refund_no`   varchar(64)             DEFAULT NULL COMMENT '渠道侧退款单号，人工退款时可不填',
    `finish_time`         datetime                DEFAULT NULL COMMENT '退款完成/撤销时间',
    `create_time`         datetime       NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`         datetime       NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_vh_order_refund_no` (`refund_no`),
    -- 一笔订单同时只能有一张处理中的退款单；已撤销的留档，允许再发起
    KEY `idx_vh_order_refund_order` (`order_no`, `status`),
    KEY `idx_vh_order_refund_status` (`status`, `create_time`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='订单退款单：发起、确认、撤销全留痕';
