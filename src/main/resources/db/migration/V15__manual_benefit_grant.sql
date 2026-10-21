-- 手工发权益：后台线下收款与平台赠送。
-- 线下收款沿用 paid_at 计入实收；赠送金额固定为 0 且 paid_at 为空，不进入营收与佣金口径。

ALTER TABLE `vh_order`
  MODIFY COLUMN `status` varchar(16) NOT NULL DEFAULT 'pending' COMMENT 'pending/paid/closed/refunding/refunded/revoked',
  MODIFY COLUMN `channel` varchar(16) NOT NULL DEFAULT 'alipay' COMMENT '支付渠道：alipay/wechat/manual 线下收款/gift 平台赠送',
  ADD COLUMN `operator_id` bigint DEFAULT NULL COMMENT '操作员：线下收款登记/赠送发起的管理员',
  ADD COLUMN `remark` varchar(255) DEFAULT NULL COMMENT '内部备注：收款说明或赠送原因，不对用户展示',
  ADD COLUMN `request_id` varchar(64) DEFAULT NULL COMMENT '赠送请求幂等号',
  ADD COLUMN `revoke_reason` varchar(200) DEFAULT NULL COMMENT '撤销赠送原因',
  ADD COLUMN `revoke_operator` bigint DEFAULT NULL COMMENT '撤销赠送的管理员',
  ADD COLUMN `revoke_at` datetime DEFAULT NULL COMMENT '撤销赠送时间',
  ADD COLUMN `manual_receipt_key` varchar(64) GENERATED ALWAYS AS (if(`channel` = 'manual', `trade_no`, NULL)) STORED COMMENT '线下收款凭证号去重键',
  ADD UNIQUE KEY `uk_vh_order_request` (`request_id`),
  ADD UNIQUE KEY `uk_vh_order_manual_receipt` (`manual_receipt_key`);

ALTER TABLE `vh_agent_credit`
  MODIFY COLUMN `kind` varchar(32) NOT NULL COMMENT '类型：welcome 新人赠送 / purchase 购买 / gift 平台赠送 / consume 消耗 / refund 退款冲正 / revoke 赠送撤销',
  ADD COLUMN `order_no` varchar(32) DEFAULT NULL COMMENT '关联订单号：购买、赠送与冲正流水',
  ADD KEY `idx_vh_agent_credit_order` (`order_no`);
