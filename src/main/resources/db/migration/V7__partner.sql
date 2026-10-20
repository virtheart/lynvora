-- V7 推广伙伴（代理）：身份、归因、佣金。
--
-- 为什么不把 inviter_id 塞进 vh_user：归因是伙伴域的事实，账号表只放账号本身；
-- 查「谁邀请了谁」走 vh_partner_referral 的唯一索引即可。
--
-- 邀请码由服务端随机生成（6 位，去掉 I/L/O/U），唯一索引兜住并发冲突；
-- 不再用 userId 派生——换算法会让已经发出去、印在二维码里的码失效。
--
-- 佣金按「会员订单实付金额 × 下单时的等级费率」计，费率与金额都写快照：
-- 后续调价、升级不该改写历史流水。

CREATE TABLE `vh_partner`
(
    `id`          bigint      NOT NULL COMMENT 'ID，同时是伙伴的用户ID（一人一行）',
    `user_id`     bigint      NOT NULL COMMENT '用户ID',
    `invite_code` varchar(12) NOT NULL COMMENT '6 位邀请码，字符表去掉 I/L/O/U',
    `status`      tinyint     NOT NULL DEFAULT '1' COMMENT '状态：1正常 0停用（停用后码失效，已有归因保留）',
    `create_time` datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_vh_partner_user` (`user_id`),
    UNIQUE KEY `uk_vh_partner_code` (`invite_code`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='推广伙伴：一个用户一行，持有唯一邀请码';

CREATE TABLE `vh_partner_referral`
(
    `id`          bigint      NOT NULL COMMENT 'ID',
    `inviter_id`  bigint      NOT NULL COMMENT '邀请人的用户ID',
    `invitee_id`  bigint      NOT NULL COMMENT '被邀请人的用户ID',
    `invite_code` varchar(12) NOT NULL COMMENT '注册时使用的邀请码快照',
    `source`      varchar(32)          DEFAULT NULL COMMENT '来源：web / app / miniprogram，注册链路传入',
    `create_time` datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    -- 被邀请人终身只归一个邀请人：重复提交、并发注册都只会留下第一条
    UNIQUE KEY `uk_vh_partner_referral_invitee` (`invitee_id`),
    KEY `idx_vh_partner_referral_inviter` (`inviter_id`, `create_time`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='推广归因：被邀请人终身只归一个邀请人';

CREATE TABLE `vh_partner_commission`
(
    `id`           bigint         NOT NULL COMMENT 'ID',
    `partner_id`   bigint         NOT NULL COMMENT '伙伴的用户ID（邀请人）',
    `order_no`     varchar(32)    NOT NULL COMMENT '产生佣金的订单号',
    `buyer_id`     bigint         NOT NULL COMMENT '买家用户ID',
    `order_kind`   varchar(16)    NOT NULL COMMENT '订单类型快照：membership / credit',
    `order_amount` decimal(10, 2) NOT NULL COMMENT '订单实付金额（元）',
    `rate`         decimal(5, 4)  NOT NULL COMMENT '下单时的返佣比例快照，如 0.2000',
    `amount`       decimal(10, 2) NOT NULL COMMENT '佣金金额（元）',
    `status`       varchar(16)    NOT NULL DEFAULT 'pending' COMMENT 'pending 待结算 / settled 已结算 / reversed 已冲正',
    `settle_time`  datetime                DEFAULT NULL COMMENT '结算时间',
    `reverse_note` varchar(255)            DEFAULT NULL COMMENT '冲正原因',
    `create_time`  datetime       NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`  datetime       NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    -- 一笔订单最多一条佣金：支付回调重放、主动查询补发货都不会重复计佣
    UNIQUE KEY `uk_vh_partner_commission_order` (`order_no`),
    KEY `idx_vh_partner_commission_partner` (`partner_id`, `status`, `create_time`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='推广佣金流水：金额与费率均为下单时快照';
