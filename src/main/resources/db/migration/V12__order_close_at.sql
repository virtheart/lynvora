-- 关单时刻：记录系统判定「超时未支付」的时间（UTC）。
-- 用途：审计超时关单；排查「关单后又收到支付成功」时，能看清关单发生在什么时候。
ALTER TABLE vh_order
    ADD COLUMN close_at DATETIME NULL COMMENT '关单时间（UTC）' AFTER refund_operator;
