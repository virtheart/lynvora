-- 支付异常标记：验签通过、但金额与本地订单不一致等「钱到了却不敢发货」的情况。
-- 有值的订单不会被超时关单自动关闭，需要人工核对（渠道后台退款或补单）。
ALTER TABLE vh_order
    ADD COLUMN pay_anomaly VARCHAR(200) NULL COMMENT '支付异常说明' AFTER close_at;
