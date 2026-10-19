-- V1 基线：全部表结构 + 首次上线所需的基础数据。
--
-- 这份文件由原来的 db/schema.sql 迁移而来，内容等价，只去掉了 CREATE DATABASE / USE：
-- Flyway 在连接串指定的库里执行，库本身由部署时创建。
--
-- 已有数据库接入 Flyway 时走 baseline（见 application.yaml 的 baseline-on-migrate）：
-- 非空 schema 会被标记为「已到 V1」而不执行本文件，后续版本从 V2 开始增量应用；
-- 全新空库则从 V1 顺序执行到最新。
--
-- 基础数据包含：角色、admin/virtheart 两个账号、会员套餐、行业字典、
-- 系统配置、邮件模板、支付渠道参数、LLM 模型行。密钥一律留空，由后台填写。

SET NAMES utf8mb4;
-- Database setup

SET FOREIGN_KEY_CHECKS = 0;

DROP TABLE IF EXISTS `vh_role`;

CREATE TABLE `vh_role`
(
    `id`          bigint   NOT NULL COMMENT 'ID',
    `code`        varchar(64)       DEFAULT NULL COMMENT '角色标识',
    `name`        varchar(64)       DEFAULT NULL COMMENT '角色名称',
    `remark`      varchar(255)      DEFAULT NULL COMMENT '备注',
    `status`      tinyint  NOT NULL DEFAULT '1' COMMENT '状态：1启用 0禁用',
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`     tinyint  NOT NULL DEFAULT '0' COMMENT '逻辑删除：0正常 1已删除',
    PRIMARY KEY (`id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='角色表';

DROP TABLE IF EXISTS `vh_user`;

CREATE TABLE `vh_user`
(
    `id`              bigint       NOT NULL COMMENT 'ID',
    `username`        varchar(64)           DEFAULT NULL COMMENT '账号',
    `password`        varchar(100)          DEFAULT NULL COMMENT '密码',
    `nickname`        varchar(64)  NOT NULL COMMENT '昵称',
    `avatar`          varchar(255)          DEFAULT NULL COMMENT '头像',
    `email`           varchar(128)          DEFAULT NULL COMMENT '邮箱',
    `phone`           varchar(20)           DEFAULT NULL COMMENT '手机号；NULL=未绑定，扫码注册的账号拿不到它',
    `wx_unionid`      varchar(255)          DEFAULT NULL COMMENT '微信unionid，认人的标识；非微信账号为 NULL',
    `alipay_user_id`  varchar(255)          DEFAULT NULL COMMENT '支付宝用户ID（2088开头），认人的标识；非支付宝账号为 NULL',
    `status`          tinyint      NOT NULL DEFAULT '1' COMMENT '状态',
    `last_login_time` datetime              DEFAULT NULL COMMENT '最近登录时间',
    `create_time`     datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`     datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`         tinyint      NOT NULL DEFAULT '0' COMMENT '逻辑删除：0正常 1已删除',
    `delete_at`       datetime              DEFAULT NULL COMMENT '注销冷冻期截止时间；非 NULL=已申请注销，到期由任务物理删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_vh_user_wx_unionid` (`wx_unionid`),
    UNIQUE KEY `uk_vh_user_alipay` (`alipay_user_id`),
    UNIQUE KEY `uk_vh_user_username` (`username`),
    UNIQUE KEY `uk_vh_user_email` (`email`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='用户表';

DROP TABLE IF EXISTS `vh_user_role`;

CREATE TABLE `vh_user_role`
(
    `id`          bigint   NOT NULL COMMENT 'ID',
    `user_id`     bigint   NOT NULL COMMENT '用户ID',
    `role_id`     bigint   NOT NULL COMMENT '角色ID',
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`     tinyint  NOT NULL DEFAULT '0' COMMENT '逻辑删除：0正常 1已删除',
    PRIMARY KEY (`id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='用户角色关联表';

DROP TABLE IF EXISTS `vh_user_profile`;

CREATE TABLE `vh_user_profile`
(
    `id`               bigint      NOT NULL COMMENT 'ID',
    `user_id`          bigint      NOT NULL COMMENT '用户ID',
    `real_name`        varchar(64)          DEFAULT NULL COMMENT '真实姓名',
    `phone`            varchar(32)          DEFAULT NULL COMMENT '联系电话',
    `email`            varchar(128)         DEFAULT NULL COMMENT '联系邮箱',
    `city_code`        varchar(12)          DEFAULT NULL COMMENT '所在城市编码，指向 vh_region.adcode',
    `job_status`       varchar(32)          DEFAULT NULL COMMENT '求职状态：在校/在职/离职/待业',
    `graduation_year`  smallint             DEFAULT NULL COMMENT '毕业年份',
    `target_role`      varchar(128)         DEFAULT NULL COMMENT '目标岗位',
    `target_city`      varchar(64)          DEFAULT NULL COMMENT '期望城市',
    `expected_salary`  varchar(64)          DEFAULT NULL COMMENT '期望薪资',
    `educations`       json                 DEFAULT NULL COMMENT '教育经历 [{school,major,degree,startYear,endYear}]',
    `experiences`      json                 DEFAULT NULL COMMENT '工作/实习/项目经历 [{company,title,type,startDate,endDate,description}]',
    `skills`           json                 DEFAULT NULL COMMENT '技能 [{name,level}]',
    `summary`          text COMMENT '自我评价',
    `create_time`      datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`      datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`          tinyint     NOT NULL DEFAULT '0' COMMENT '逻辑删除：0正常 1已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_vh_user_profile_user` (`user_id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='求职者资料：教育/经历/技能三段 JSON 存储';

DROP TABLE IF EXISTS `vh_company`;

CREATE TABLE `vh_company`
(
    `id`                 bigint      NOT NULL COMMENT 'ID',
    `name`               varchar(128) NOT NULL COMMENT '展示用简称',
    `full_name`          varchar(128) NOT NULL COMMENT '工商全称',
    `industry_code`      varchar(32) NOT NULL COMMENT '所属行业编码，指向 vh_dict(code, type=industry)',
    `ownership`          varchar(16) NOT NULL COMMENT '企业性质：国企/央企/外资/合资/民营/事业单位/其他',
    `about`              text COMMENT '机构简介',
    `status`             tinyint     NOT NULL DEFAULT '1' COMMENT '状态：1启用 0停用',
    `create_time`        datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`        datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`            tinyint     NOT NULL DEFAULT '0' COMMENT '逻辑删除：0正常 1已删除',
    PRIMARY KEY (`id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='公司表';

DROP TABLE IF EXISTS `vh_position`;

CREATE TABLE `vh_position`
(
    `id`                     bigint       NOT NULL COMMENT 'ID',
    `company_id`             bigint       NOT NULL COMMENT '所属公司ID',
    `city_code`              varchar(12)           DEFAULT NULL COMMENT '工作城市编码，指向 vh_region.adcode；NULL=未注明',
    `title`                  varchar(128) NOT NULL COMMENT '职位名称',
    `batch_year`             smallint              DEFAULT NULL COMMENT '招聘批次年份，"2027 届"记 2027；社会招聘为 NULL',
    `batch_season`           varchar(16)           DEFAULT NULL COMMENT '招聘季：秋招/春招/社会招聘',
    `education_floor`        varchar(16)           DEFAULT NULL COMMENT '学历要求下限：不限/大专/本科/硕士/博士；NULL=公告未注明',
    `age_requirement`        varchar(64)           DEFAULT NULL COMMENT '年龄限制，照公告原文',
    `experience_requirement` varchar(128)          DEFAULT NULL COMMENT '工作经验',
    `requirements`           text COMMENT '岗位要求，公告原文',
    `deadline`               datetime              DEFAULT NULL COMMENT '投递截止时间；NULL=公告未注明',
    `source_url`             varchar(512)          DEFAULT NULL COMMENT '公告原文地址，会员权益字段',
    `apply_url`              varchar(512)          DEFAULT NULL COMMENT '网申入口地址，会员权益字段',
    `status`                 tinyint      NOT NULL DEFAULT '1' COMMENT '状态：1上架 0下架',
    `create_time`            datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间，即收录日期',
    `update_time`            datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`                tinyint      NOT NULL DEFAULT '0' COMMENT '逻辑删除：0正常 1已删除',
    PRIMARY KEY (`id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='岗位表';

DROP TABLE IF EXISTS `vh_file`;

CREATE TABLE `vh_file`
(
    `id`          bigint       NOT NULL COMMENT 'ID',
    `object_key`  varchar(255) NOT NULL COMMENT '桶内完整对象名，不含域名与桶名',
    `original`    varchar(255) NOT NULL COMMENT '上传时的原始文件名，仅供展示与下载',
    `type`        varchar(128) NOT NULL COMMENT 'MIME，按扩展名判定，不信客户端声明',
    `file_size`   bigint       NOT NULL COMMENT '字节数',
    `scene`       varchar(32)  NOT NULL COMMENT '业务场景码，决定对象名前缀',
    `uploader_id` bigint       NOT NULL COMMENT '上传者用户ID',
    `create_time` datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`     tinyint      NOT NULL DEFAULT '0' COMMENT '逻辑删除：0正常 1已删除',
    PRIMARY KEY (`id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='文件表';

DROP TABLE IF EXISTS `vh_plan`;

CREATE TABLE `vh_plan`
(
    `id`            bigint         NOT NULL COMMENT 'ID',
    `code`          varchar(64)    NOT NULL COMMENT '套餐编码，程序按它认套餐，不按中文名',
    `name`          varchar(64)    NOT NULL COMMENT '套餐名称',
    `price`         decimal(10, 2) NOT NULL COMMENT '价格（元）',
    `period_months` smallint       NOT NULL COMMENT '有效期（月）：12 = 年付',
    `description`   varchar(255)            DEFAULT NULL COMMENT '一句话说明',
    `features`      text COMMENT '权益清单，一行一条',
    `status`        tinyint        NOT NULL DEFAULT '1' COMMENT '状态：1上架 0下架',
    `create_time`   datetime       NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`   datetime       NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`       tinyint        NOT NULL DEFAULT '0' COMMENT '逻辑删除：0正常 1已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_vh_plan_code` (`code`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='会员套餐表：目前只有一个年付全能套餐';

DROP TABLE IF EXISTS `vh_membership`;

CREATE TABLE `vh_membership`
(
    `id`          bigint   NOT NULL COMMENT 'ID',
    `user_id`     bigint   NOT NULL COMMENT '用户ID',
    `plan_id`     bigint   NOT NULL COMMENT '套餐ID',
    `start_time`  datetime NOT NULL COMMENT '本次生效起点',
    `end_time`    datetime NOT NULL COMMENT '到期时间，续费在此基础上顺延',
    `status`      tinyint  NOT NULL DEFAULT '1' COMMENT '状态：1有效 0失效',
    `auto_renew`  tinyint  NOT NULL DEFAULT '0' COMMENT '0 本次开通 1 到期自动续订；到期由系统备好续费订单并通知',
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`     tinyint  NOT NULL DEFAULT '0' COMMENT '逻辑删除：0正常 1已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_vh_membership_user` (`user_id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='会员表：一个用户一条，续费顺延 end_time，不堆历史行';

DROP TABLE IF EXISTS `vh_agent_credit`;

CREATE TABLE `vh_agent_credit`
(
    `id`             bigint         NOT NULL COMMENT 'ID',
    `user_id`        bigint         NOT NULL COMMENT '用户ID',
    `change_credits` int            NOT NULL COMMENT '本次变动：正数获得，负数消耗',
    `kind`           varchar(32)    NOT NULL COMMENT '类型：welcome 新人赠送 / purchase 购买 / consume 消耗',
    `amount_yuan`    decimal(10, 2)          DEFAULT NULL COMMENT '购买金额（元），仅 purchase 有值',
    `remark`         varchar(255)            DEFAULT NULL COMMENT '备注',
    `create_time`    datetime       NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`    datetime       NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`        tinyint        NOT NULL DEFAULT '0' COMMENT '逻辑删除：0正常 1已删除',
    `welcome_key`    bigint GENERATED ALWAYS AS (if(`kind` = 'welcome', `user_id`, NULL)) STORED COMMENT '新人赠送去重键：同一用户只允许一条 welcome 流水',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_vh_agent_credit_welcome` (`welcome_key`),
    KEY `idx_vh_agent_credit_user` (`user_id`, `create_time`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='Agent 额度流水表：余额 = SUM(change_credits)，不存冗余余额列';

DROP TABLE IF EXISTS `vh_dict`;

CREATE TABLE `vh_dict`
(
    `id`          bigint      NOT NULL COMMENT 'ID',
    `type`        varchar(32) NOT NULL COMMENT '字典类型：industry 行业；后续可扩专业技能等',
    `parent_id`   bigint      NOT NULL DEFAULT '0' COMMENT '父节点ID，0 表示顶级',
    `code`        varchar(32) NOT NULL COMMENT '同一类型内唯一的编码：行业门类 A-T、大类两位数字',
    `name`        varchar(64) NOT NULL COMMENT '展示名称',
    `level`       tinyint     NOT NULL DEFAULT '1' COMMENT '层级，从 1 开始',
    `sort`        int         NOT NULL DEFAULT '0' COMMENT '同级排序，小的在前',
    `status`      tinyint     NOT NULL DEFAULT '1' COMMENT '状态：1启用 0停用',
    `create_time` datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`     tinyint     NOT NULL DEFAULT '0' COMMENT '逻辑删除：0正常 1已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_vh_dict_type_code` (`type`, `code`),
    KEY `idx_vh_dict_type_parent` (`type`, `parent_id`, `sort`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='通用字典表：行业等可选值，父子结构，一张表装多类';

DROP TABLE IF EXISTS `vh_region`;

CREATE TABLE `vh_region`
(
    `id`          bigint      NOT NULL COMMENT 'ID',
    `parent_id`   bigint      NOT NULL DEFAULT '0' COMMENT '父级ID，0 表示省级',
    `adcode`      varchar(12) NOT NULL COMMENT '行政区划代码（国标 6 位）',
    `name`        varchar(64) NOT NULL COMMENT '名称',
    `short_name`  varchar(32)          DEFAULT NULL COMMENT '简称，如「贵州」',
    `level`       tinyint     NOT NULL COMMENT '层级：1 省级 2 市级',
    `sort`        int         NOT NULL DEFAULT '0' COMMENT '同级排序',
    `status`      tinyint     NOT NULL DEFAULT '1' COMMENT '状态：1启用 0停用',
    `create_time` datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`     tinyint     NOT NULL DEFAULT '0' COMMENT '逻辑删除：0正常 1已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_vh_region_adcode` (`adcode`),
    KEY `idx_vh_region_parent` (`parent_id`, `sort`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='行政区划表：省-市两级，代码用国标；直辖市的省级行同时充当城市';

DROP TABLE IF EXISTS `vh_config`;

CREATE TABLE `vh_config`
(
    `id`           bigint       NOT NULL COMMENT 'ID',
    `cfg_key`      varchar(64)  NOT NULL COMMENT '配置键，全局唯一',
    `cfg_value`    varchar(1024)         DEFAULT NULL COMMENT '配置值；secret 类型出参掩码。支付密钥不在这里，见 vh_pay_channel',
    `cfg_group`    varchar(32)  NOT NULL COMMENT '分组：mail / site / payment，后台按它分卡片',
    `label`        varchar(64)  NOT NULL COMMENT '后台展示名',
    `description`  varchar(255)          DEFAULT NULL COMMENT '填什么、去哪儿拿',
    `value_type`   varchar(16)  NOT NULL DEFAULT 'string' COMMENT 'string/number/boolean/secret',
    `sort`         int          NOT NULL DEFAULT '0' COMMENT '同组内排序',
    `create_time`  datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`  datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`      tinyint      NOT NULL DEFAULT '0' COMMENT '逻辑删除：0正常 1已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_vh_config_key` (`cfg_key`),
    KEY `idx_vh_config_group` (`cfg_group`, `sort`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='系统配置：键值 + 展示元数据，后台据此生成表单，新增配置项不用改前端';

DROP TABLE IF EXISTS `vh_mail_template`;

CREATE TABLE `vh_mail_template`
(
    `id`          bigint       NOT NULL COMMENT 'ID',
    `code`        varchar(64)  NOT NULL COMMENT '模板码，业务代码按它调用',
    `name`        varchar(64)  NOT NULL COMMENT '名称，只在后台展示',
    `subject`     varchar(255) NOT NULL COMMENT '主题，可含 {{变量}}',
    `body`        text         NOT NULL COMMENT 'HTML 正文，占位符写法 {{key}}',
    `variables`   varchar(255)          DEFAULT NULL COMMENT '可用变量说明，逗号分隔，仅供后台提示',
    `status`      tinyint      NOT NULL DEFAULT '1' COMMENT '状态：1启用 0停用',
    `create_time` datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`     tinyint      NOT NULL DEFAULT '0' COMMENT '逻辑删除：0正常 1已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_vh_mail_template_code` (`code`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='邮件模板：业务只传模板码与参数，正文与主题由运营在后台维护';



-- 内置角色与初始账号。角色码与 BuiltInRole 枚举一致；password 是 BCrypt 散列，登录侧用 BCryptPasswordEncoder 校验。
-- 两个账号都是运维账号，不是业务数据：
--   admin     平台管理员（admin 角色），只能改密码，不承载业务数据；
--   virtheart 站点所有者账号（user 角色），已绑定邮箱 / 手机号 / 微信 unionid。
-- 密码散列与线上一致，部署后请立刻在「账号安全」里改成自己的新密码。
INSERT INTO `vh_role` (`id`, `code`, `name`, `remark`)
VALUES (2111053215909855233, 'admin', '超级管理员', '可访问用户管理与后续平台管理接口'),
       (2111053215909855234, 'user', '普通用户', '求职进展、投递记录与 AI 会话的归属主体');

INSERT INTO `vh_user` (`id`, `username`, `password`, `nickname`, `avatar`, `email`, `phone`, `wx_unionid`, `status`)
VALUES (2111053215909855235, 'admin', '$2a$10$6EGKZVyNVZsKvvNBPRgur.myiSdEWMqNLy/Z45QrINemAMJKO1HCa', '超级管理员',
        NULL, NULL, NULL, NULL, 1),
       (2111531993710514177, 'virtheart', '$2a$10$3k.7U7PyZczhKywA9HHMMuEz4IlA7C7EcbOha0c4Ptirsy81qEpFG', 'Lucsky',
        'avatar/202610/42cc3d98070f4a4484e7abd1e9c30c46.jpg', 'chenchun@virtheart.com', '19288304637',
        'oV8yD6lrXVTuUZosAKNQzSkrjCaA', 1);

INSERT INTO `vh_user_role` (`id`, `user_id`, `role_id`)
VALUES (2111053215909855236, 2111053215909855235, 2111053215909855233),
       (2111531997695102978, 2111531993710514177, 2111053215909855234);

-- 会员套餐：目前只有一个年付全能套餐，29.9 元 / 年，开通后全部功能可用。
INSERT INTO `vh_plan` (`id`, `code`, `name`, `price`, `period_months`, `description`, `features`)
VALUES (2111053215909855239, 'annual_all', '年度全能会员', 29.90, 12, '29.9 元 / 年，开通后可用全部功能',
        '职位库全量筛选与订阅\n求职进展不限条数与历史编辑\n简历多版本与 AI 改写\n投递截止与面试提醒\nAI 会话按 Agent 额度使用');

-- 行业门类（GB/T 4754 国民经济行业分类，20 个门类）。大类由后台按需在门类下新增，编码用两位数字。
INSERT INTO `vh_dict` (`id`, `type`, `parent_id`, `code`, `name`, `level`, `sort`)
VALUES (2111400000000000101, 'industry', 0, 'A', '农、林、牧、渔业', 1, 1),
       (2111400000000000102, 'industry', 0, 'B', '采矿业', 1, 2),
       (2111400000000000103, 'industry', 0, 'C', '制造业', 1, 3),
       (2111400000000000104, 'industry', 0, 'D', '电力、热力、燃气及水生产和供应业', 1, 4),
       (2111400000000000105, 'industry', 0, 'E', '建筑业', 1, 5),
       (2111400000000000106, 'industry', 0, 'F', '批发和零售业', 1, 6),
       (2111400000000000107, 'industry', 0, 'G', '交通运输、仓储和邮政业', 1, 7),
       (2111400000000000108, 'industry', 0, 'H', '住宿和餐饮业', 1, 8),
       (2111400000000000109, 'industry', 0, 'I', '信息传输、软件和信息技术服务业', 1, 9),
       (2111400000000000110, 'industry', 0, 'J', '金融业', 1, 10),
       (2111400000000000111, 'industry', 0, 'K', '房地产业', 1, 11),
       (2111400000000000112, 'industry', 0, 'L', '租赁和商务服务业', 1, 12),
       (2111400000000000113, 'industry', 0, 'M', '科学研究和技术服务业', 1, 13),
       (2111400000000000114, 'industry', 0, 'N', '水利、环境和公共设施管理业', 1, 14),
       (2111400000000000115, 'industry', 0, 'O', '居民服务、修理和其他服务业', 1, 15),
       (2111400000000000116, 'industry', 0, 'P', '教育', 1, 16),
       (2111400000000000117, 'industry', 0, 'Q', '卫生和社会工作', 1, 17),
       (2111400000000000118, 'industry', 0, 'R', '文化、体育和娱乐业', 1, 18),
       (2111400000000000119, 'industry', 0, 'S', '公共管理、社会保障和社会组织', 1, 19),
       (2111400000000000120, 'industry', 0, 'T', '国际组织', 1, 20);

-- 行业大类（GB/T 4754-2017，97 条）：挂在对应门类下，公司表存的是这里的两位数字编码。
INSERT INTO `vh_dict` (`id`, `type`, `parent_id`, `code`, `name`, `level`, `sort`)
VALUES
       (2111400000000000201, 'industry', 2111400000000000101, '01', '农业', 2, 1),
       (2111400000000000202, 'industry', 2111400000000000101, '02', '林业', 2, 2),
       (2111400000000000203, 'industry', 2111400000000000101, '03', '畜牧业', 2, 3),
       (2111400000000000204, 'industry', 2111400000000000101, '04', '渔业', 2, 4),
       (2111400000000000205, 'industry', 2111400000000000101, '05', '农、林、牧、渔专业及辅助性活动', 2, 5),
       (2111400000000000206, 'industry', 2111400000000000102, '06', '煤炭开采和洗选业', 2, 6),
       (2111400000000000207, 'industry', 2111400000000000102, '07', '石油和天然气开采业', 2, 7),
       (2111400000000000208, 'industry', 2111400000000000102, '08', '黑色金属矿采选业', 2, 8),
       (2111400000000000209, 'industry', 2111400000000000102, '09', '有色金属矿采选业', 2, 9),
       (2111400000000000210, 'industry', 2111400000000000102, '10', '非金属矿采选业', 2, 10),
       (2111400000000000211, 'industry', 2111400000000000102, '11', '开采专业及辅助性活动', 2, 11),
       (2111400000000000212, 'industry', 2111400000000000102, '12', '其他采矿业', 2, 12),
       (2111400000000000213, 'industry', 2111400000000000103, '13', '农副食品加工业', 2, 13),
       (2111400000000000214, 'industry', 2111400000000000103, '14', '食品制造业', 2, 14),
       (2111400000000000215, 'industry', 2111400000000000103, '15', '酒、饮料和精制茶制造业', 2, 15),
       (2111400000000000216, 'industry', 2111400000000000103, '16', '烟草制品业', 2, 16),
       (2111400000000000217, 'industry', 2111400000000000103, '17', '纺织业', 2, 17),
       (2111400000000000218, 'industry', 2111400000000000103, '18', '纺织服装、服饰业', 2, 18),
       (2111400000000000219, 'industry', 2111400000000000103, '19', '皮革、毛皮、羽毛及其制品和制鞋业', 2, 19),
       (2111400000000000220, 'industry', 2111400000000000103, '20', '木材加工和木、竹、藤、棕、草制品业', 2, 20),
       (2111400000000000221, 'industry', 2111400000000000103, '21', '家具制造业', 2, 21),
       (2111400000000000222, 'industry', 2111400000000000103, '22', '造纸和纸制品业', 2, 22),
       (2111400000000000223, 'industry', 2111400000000000103, '23', '印刷和记录媒介复制业', 2, 23),
       (2111400000000000224, 'industry', 2111400000000000103, '24', '文教、工美、体育和娱乐用品制造业', 2, 24),
       (2111400000000000225, 'industry', 2111400000000000103, '25', '石油、煤炭及其他燃料加工业', 2, 25),
       (2111400000000000226, 'industry', 2111400000000000103, '26', '化学原料和化学制品制造业', 2, 26),
       (2111400000000000227, 'industry', 2111400000000000103, '27', '医药制造业', 2, 27),
       (2111400000000000228, 'industry', 2111400000000000103, '28', '化学纤维制造业', 2, 28),
       (2111400000000000229, 'industry', 2111400000000000103, '29', '橡胶和塑料制品业', 2, 29),
       (2111400000000000230, 'industry', 2111400000000000103, '30', '非金属矿物制品业', 2, 30),
       (2111400000000000231, 'industry', 2111400000000000103, '31', '黑色金属冶炼和压延加工业', 2, 31),
       (2111400000000000232, 'industry', 2111400000000000103, '32', '有色金属冶炼和压延加工业', 2, 32),
       (2111400000000000233, 'industry', 2111400000000000103, '33', '金属制品业', 2, 33),
       (2111400000000000234, 'industry', 2111400000000000103, '34', '通用设备制造业', 2, 34),
       (2111400000000000235, 'industry', 2111400000000000103, '35', '专用设备制造业', 2, 35),
       (2111400000000000236, 'industry', 2111400000000000103, '36', '汽车制造业', 2, 36),
       (2111400000000000237, 'industry', 2111400000000000103, '37', '铁路、船舶、航空航天和其他运输设备制造业', 2, 37),
       (2111400000000000238, 'industry', 2111400000000000103, '38', '电气机械和器材制造业', 2, 38),
       (2111400000000000239, 'industry', 2111400000000000103, '39', '计算机、通信和其他电子设备制造业', 2, 39),
       (2111400000000000240, 'industry', 2111400000000000103, '40', '仪器仪表制造业', 2, 40),
       (2111400000000000241, 'industry', 2111400000000000103, '41', '其他制造业', 2, 41),
       (2111400000000000242, 'industry', 2111400000000000103, '42', '废弃资源综合利用业', 2, 42),
       (2111400000000000243, 'industry', 2111400000000000103, '43', '金属制品、机械和设备修理业', 2, 43),
       (2111400000000000244, 'industry', 2111400000000000104, '44', '电力、热力生产和供应业', 2, 44),
       (2111400000000000245, 'industry', 2111400000000000104, '45', '燃气生产和供应业', 2, 45),
       (2111400000000000246, 'industry', 2111400000000000104, '46', '水的生产和供应业', 2, 46),
       (2111400000000000247, 'industry', 2111400000000000105, '47', '房屋建筑业', 2, 47),
       (2111400000000000248, 'industry', 2111400000000000105, '48', '土木工程建筑业', 2, 48),
       (2111400000000000249, 'industry', 2111400000000000105, '49', '建筑安装业', 2, 49),
       (2111400000000000250, 'industry', 2111400000000000105, '50', '建筑装饰、装修和其他建筑业', 2, 50),
       (2111400000000000251, 'industry', 2111400000000000106, '51', '批发业', 2, 51),
       (2111400000000000252, 'industry', 2111400000000000106, '52', '零售业', 2, 52),
       (2111400000000000253, 'industry', 2111400000000000107, '53', '铁路运输业', 2, 53),
       (2111400000000000254, 'industry', 2111400000000000107, '54', '道路运输业', 2, 54),
       (2111400000000000255, 'industry', 2111400000000000107, '55', '水上运输业', 2, 55),
       (2111400000000000256, 'industry', 2111400000000000107, '56', '航空运输业', 2, 56),
       (2111400000000000257, 'industry', 2111400000000000107, '57', '管道运输业', 2, 57),
       (2111400000000000258, 'industry', 2111400000000000107, '58', '多式联运和运输代理业', 2, 58),
       (2111400000000000259, 'industry', 2111400000000000107, '59', '装卸搬运和仓储业', 2, 59),
       (2111400000000000260, 'industry', 2111400000000000107, '60', '邮政业', 2, 60),
       (2111400000000000261, 'industry', 2111400000000000108, '61', '住宿业', 2, 61),
       (2111400000000000262, 'industry', 2111400000000000108, '62', '餐饮业', 2, 62),
       (2111400000000000263, 'industry', 2111400000000000109, '63', '电信、广播电视和卫星传输服务', 2, 63),
       (2111400000000000264, 'industry', 2111400000000000109, '64', '互联网和相关服务', 2, 64),
       (2111400000000000265, 'industry', 2111400000000000109, '65', '软件和信息技术服务业', 2, 65),
       (2111400000000000266, 'industry', 2111400000000000110, '66', '货币金融服务', 2, 66),
       (2111400000000000267, 'industry', 2111400000000000110, '67', '资本市场服务', 2, 67),
       (2111400000000000268, 'industry', 2111400000000000110, '68', '保险业', 2, 68),
       (2111400000000000269, 'industry', 2111400000000000110, '69', '其他金融业', 2, 69),
       (2111400000000000270, 'industry', 2111400000000000111, '70', '房地产业', 2, 70),
       (2111400000000000271, 'industry', 2111400000000000112, '71', '租赁业', 2, 71),
       (2111400000000000272, 'industry', 2111400000000000112, '72', '商务服务业', 2, 72),
       (2111400000000000273, 'industry', 2111400000000000113, '73', '研究和试验发展', 2, 73),
       (2111400000000000274, 'industry', 2111400000000000113, '74', '专业技术服务业', 2, 74),
       (2111400000000000275, 'industry', 2111400000000000113, '75', '科技推广和应用服务业', 2, 75),
       (2111400000000000276, 'industry', 2111400000000000114, '76', '水利管理业', 2, 76),
       (2111400000000000277, 'industry', 2111400000000000114, '77', '生态保护和环境治理业', 2, 77),
       (2111400000000000278, 'industry', 2111400000000000114, '78', '公共设施管理业', 2, 78),
       (2111400000000000279, 'industry', 2111400000000000114, '79', '土地管理业', 2, 79),
       (2111400000000000280, 'industry', 2111400000000000115, '80', '居民服务业', 2, 80),
       (2111400000000000281, 'industry', 2111400000000000115, '81', '机动车、电子产品和日用产品修理业', 2, 81),
       (2111400000000000282, 'industry', 2111400000000000115, '82', '其他服务业', 2, 82),
       (2111400000000000283, 'industry', 2111400000000000116, '83', '教育', 2, 83),
       (2111400000000000284, 'industry', 2111400000000000117, '84', '卫生', 2, 84),
       (2111400000000000285, 'industry', 2111400000000000117, '85', '社会工作', 2, 85),
       (2111400000000000286, 'industry', 2111400000000000118, '86', '新闻和出版业', 2, 86),
       (2111400000000000287, 'industry', 2111400000000000118, '87', '广播、电视、电影和录音制作业', 2, 87),
       (2111400000000000288, 'industry', 2111400000000000118, '88', '文化艺术业', 2, 88),
       (2111400000000000289, 'industry', 2111400000000000118, '89', '体育', 2, 89),
       (2111400000000000290, 'industry', 2111400000000000118, '90', '娱乐业', 2, 90),
       (2111400000000000291, 'industry', 2111400000000000119, '91', '中国共产党机关', 2, 91),
       (2111400000000000292, 'industry', 2111400000000000119, '92', '国家机构', 2, 92),
       (2111400000000000293, 'industry', 2111400000000000119, '93', '人民政协、民主党派', 2, 93),
       (2111400000000000294, 'industry', 2111400000000000119, '94', '社会保障', 2, 94),
       (2111400000000000295, 'industry', 2111400000000000119, '95', '群众团体、社会团体和其他成员组织', 2, 95),
       (2111400000000000296, 'industry', 2111400000000000119, '96', '基层群众自治组织及其他组织', 2, 96),
       (2111400000000000297, 'industry', 2111400000000000120, '97', '国际组织', 2, 97);

-- 行政区划数据量大（34 个省级 + 342 个市级），单独放在 db/seed/vh_region.sql，建库后导入一次。


-- 系统配置：邮箱走飞书企业邮箱，secret 项在后台只显示掩码，留空表示不修改。
-- 所有 secret 一律留空，部署后由运维在「系统设置」里填写；对应的功能开关默认关闭，
-- 避免密钥没填就对外报错。开通顺序见文件头的「上线检查清单」。
INSERT INTO `vh_config` (`id`, `cfg_key`, `cfg_value`, `cfg_group`, `label`, `description`, `value_type`, `sort`)
VALUES (2111500000000000101, 'mail.enabled', '0', 'mail', '启用邮件', '关闭后业务侧发信一律跳过（提醒、验证码等）；填好 SMTP 密码后再打开', 'boolean', 1),
       (2111500000000000102, 'mail.from_name', '通知邮箱', 'mail', '发件人名称', '收件人看到的发件人显示名', 'string', 2),
       (2111500000000000103, 'mail.from_address', 'notify@virtheart.com', 'mail', '发件地址', '必须与 SMTP 登录账号一致，否则企业邮箱会拒发', 'string', 3),
       (2111500000000000104, 'mail.smtp_host', 'smtp.feishu.cn', 'mail', 'SMTP 地址', '飞书企业邮箱：smtp.feishu.cn', 'string', 4),
       (2111500000000000105, 'mail.smtp_security', 'ssl', 'mail', 'SMTP 加密方式', 'ssl 用 465 端口，starttls 用 587 端口，两者不能同时开', 'string', 5),
       (2111500000000000106, 'mail.smtp_port_ssl', '465', 'mail', 'SMTP 端口（SSL）', '加密方式为 ssl 时使用', 'number', 6),
       (2111500000000000107, 'mail.smtp_port_starttls', '587', 'mail', 'SMTP 端口（STARTTLS）', '加密方式为 starttls 时使用', 'number', 7),
       (2111500000000000108, 'mail.smtp_username', 'notify@virtheart.com', 'mail', 'SMTP 登录账号', '通常是完整邮箱地址', 'string', 8),
       (2111500000000000109, 'mail.smtp_password', '', 'mail', 'SMTP / IMAP 密码', '飞书企业邮箱的客户端专用密码；后台只显示掩码。仓库里不存明文，部署后填写', 'secret', 9),
       (2111500000000000110, 'mail.imap_host', 'imap.feishu.cn', 'mail', 'IMAP 地址', '收信用的地址，发信不需要，先留着给后续收件箱功能', 'string', 10),
       (2111500000000000111, 'mail.imap_port_ssl', '993', 'mail', 'IMAP 端口（SSL）', 'IMAP 走 993', 'number', 11),
       (2111500000000000112, 'mail.imap_port_starttls', '143', 'mail', 'IMAP 端口（STARTTLS）', 'IMAP 走 143', 'number', 12);

-- 邮件模板：{{变量}} 由 MailService 渲染，变量清单只用于后台提示
INSERT INTO `vh_mail_template` (`id`, `code`, `name`, `subject`, `body`, `variables`)
VALUES (2111500000000000201, 'test', '测试邮件', '【Lynvora】邮件通道测试',
        '<p>这是一封测试邮件，收到说明 SMTP 配置可用。</p><p>发送时间：{{now}}</p>',
        'now'),
       (2111500000000000204, 'email_code', '登录验证码', '【Lynvora】你的验证码：{{code}}',
        '<p>你的登录验证码是：</p><p style="font-size:24px;font-weight:bold;letter-spacing:4px;">{{code}}</p>'
        '<p>{{minutes}} 分钟内有效。不是你本人操作请忽略这封邮件。</p>',
        'code,minutes'),
       (2111500000000000203, 'renewal_reminder', '会员到期提醒', '【Lynvora】会员将在 {{daysLeft}} 天后到期',
        '<p>{{nickname}}，你的 Lynvora 会员将于 {{endTime}} 到期。</p>'
        '<p>你开启了到期自动续订，我们已为你准备好续费订单（{{amount}} 元），'
        '打开权益中心一键支付即可无缝续期。</p>',
        'nickname,endTime,daysLeft,amount'),
       (2111500000000000202, 'deadline_reminder', '投递截止提醒', '【Lynvora】{{company}} 的「{{positionTitle}}」{{daysLeft}} 天后截止',
        '<p>{{nickname}}，你关注的岗位快截止了：</p>'
        '<p><strong>{{company}}</strong> · {{positionTitle}}<br/>投递截止：{{deadline}}</p>'
        '<p>还有 {{daysLeft}} 天，记得安排时间投递。</p>',
        'nickname,company,positionTitle,deadline,daysLeft');

DROP TABLE IF EXISTS `vh_application`;

CREATE TABLE `vh_application`
(
    `id`               bigint       NOT NULL COMMENT 'ID',
    `user_id`          bigint       NOT NULL COMMENT '投递人',
    `position_id`      bigint                DEFAULT NULL COMMENT '来源岗位；岗位下架或删除后这条记录仍要留着',
    `company`          varchar(128) NOT NULL COMMENT '公司简称快照',
    `role`             varchar(128) NOT NULL COMMENT '职位名称快照',
    `category`         varchar(64)           DEFAULT NULL COMMENT '行业分类快照，只用于展示',
    `city`             varchar(64)           DEFAULT NULL COMMENT '工作城市快照',
    `announcement_url` varchar(512)          DEFAULT NULL COMMENT '公告地址快照',
    `apply_url`        varchar(512)          DEFAULT NULL COMMENT '网申地址快照',
    `create_time`      datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`      datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`          tinyint      NOT NULL DEFAULT '0' COMMENT '逻辑删除：0正常 1已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_vh_application_user_position` (`user_id`, `position_id`),
    KEY `idx_vh_application_user` (`user_id`, `create_time`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='投递记录：岗位信息存快照，岗位被删也不影响个人进展';

DROP TABLE IF EXISTS `vh_application_event`;

CREATE TABLE `vh_application_event`
(
    `id`             bigint      NOT NULL COMMENT 'ID',
    `application_id` bigint      NOT NULL COMMENT '所属投递',
    `stage`          varchar(32) NOT NULL COMMENT '阶段：applied/assessment/interview/intent/offer/closed',
    `step`           varchar(64)          DEFAULT NULL COMMENT '子步骤，如 一面 / 谈薪',
    `happened_on`    date        NOT NULL COMMENT '发生日期；填未来日期即排期',
    `note`           varchar(500)         DEFAULT NULL COMMENT '备注',
    `create_time`    datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `deleted`        tinyint     NOT NULL DEFAULT '0' COMMENT '逻辑删除：0正常 1已删除',
    PRIMARY KEY (`id`),
    KEY `idx_vh_application_event_app` (`application_id`, `happened_on`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='投递事件：当前阶段 = 最后一条已发生事件的阶段，不另存 stage 列';

DROP TABLE IF EXISTS `vh_order`;

CREATE TABLE `vh_order`
(
    `id`           bigint        NOT NULL COMMENT 'ID',
    `order_no`     varchar(32)   NOT NULL COMMENT '商户订单号，我们生成，全局唯一',
    `user_id`      bigint        NOT NULL COMMENT '下单人',
    `kind`         varchar(16)   NOT NULL COMMENT 'membership 会员 / credit 额度',
    `plan_id`      bigint                 DEFAULT NULL COMMENT '会员订单对应的套餐',
    `amount_yuan`  decimal(10,2) NOT NULL COMMENT '订单金额，元',
    `credits`      int                    DEFAULT NULL COMMENT '额度订单到账的 Credits',
    `auto_renew`   tinyint       NOT NULL DEFAULT '0' COMMENT '会员订单：用户选的到期自动续订，发货时写进 vh_membership',
    `status`       varchar(16)   NOT NULL DEFAULT 'pending' COMMENT 'pending/paid/closed',
    `channel`      varchar(16)   NOT NULL DEFAULT 'alipay' COMMENT '支付渠道',
    `trade_no`     varchar(64)            DEFAULT NULL COMMENT '渠道侧交易号',
    `paid_at`      datetime               DEFAULT NULL COMMENT '支付完成时间',
    `create_time`  datetime      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`  datetime      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`      tinyint       NOT NULL DEFAULT '0' COMMENT '逻辑删除：0正常 1已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_vh_order_no` (`order_no`),
    KEY `idx_vh_order_user` (`user_id`, `create_time`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='支付订单：先下单后支付，权益只在渠道回调验签通过后才发放';


DROP TABLE IF EXISTS `vh_pay_channel`;

CREATE TABLE `vh_pay_channel`
(
    `id`          bigint       NOT NULL COMMENT 'ID',
    `channel`     varchar(16)  NOT NULL COMMENT '支付渠道：alipay / wechat',
    `cfg_key`     varchar(64)  NOT NULL COMMENT '同一渠道内唯一的参数键，如 app_id',
    `cfg_value`   text                  DEFAULT NULL COMMENT '参数值；secret 类型后台掩码、接口不下发',
    `label`       varchar(64)  NOT NULL COMMENT '后台展示名',
    `description` varchar(255)          DEFAULT NULL COMMENT '填什么、去哪儿拿',
    `value_type`  varchar(16)  NOT NULL DEFAULT 'string' COMMENT 'string/number/boolean/secret',
    `sort`        int          NOT NULL DEFAULT '0' COMMENT '同渠道内排序',
    `create_time` datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`     tinyint      NOT NULL DEFAULT '0' COMMENT '逻辑删除：0正常 1已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_vh_pay_channel_key` (`channel`, `cfg_key`),
    KEY `idx_vh_pay_channel` (`channel`, `sort`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='支付渠道参数：一个渠道一行参数，密钥单独一张表，与系统配置分开管理';

-- 支付宝：生产网关，密钥与 APPID 留空。填好密钥、把 enabled 置 1 才能下单。
INSERT INTO `vh_pay_channel` (`id`, `channel`, `cfg_key`, `cfg_value`, `label`, `description`, `value_type`, `sort`)
VALUES (2111600000000000101, 'alipay', 'enabled', '0', '启用支付宝', '关着时下单直接提示未配置，避免上线后被人白拿', 'boolean', 1),
       (2111600000000000102, 'alipay', 'gateway', 'https://openapi-api.dl.alipay.com/gateway.do', '网关地址', '生产：https://openapi-api.dl.alipay.com/gateway.do；沙盒：https://openapi-sandbox.dl.alipaydev.com/gateway.do', 'string', 2),
       (2111600000000000103, 'alipay', 'app_id', '', '应用 APPID', '开放平台 → 网页/移动应用的 APPID', 'string', 3),
       (2111600000000000104, 'alipay', 'private_key', '', '应用私钥', 'RSA2 密钥对里的私钥（PKCS8，JAVA SDK 直接吃原始值，不加 PEM 头尾、不转格式）；仓库不写死密钥', 'secret', 4),
       (2111600000000000105, 'alipay', 'alipay_public_key', '', '支付宝公钥', '用于验签异步回调；注意不是「应用公钥」。仓库不写死密钥', 'secret', 5),
       (2111600000000000106, 'alipay', 'notify_url', 'https://lynvora.virtheart.com/api/pay/alipay/notify', '异步回调地址', '必须公网可达；沙盒环境只能在同网络内回调', 'string', 6),
       (2111600000000000107, 'alipay', 'return_url', 'https://lynvora.virtheart.com/benefits', '支付后回跳地址', '用户付完款浏览器跳到这里，前端据此轮询订单状态', 'string', 7);

-- 微信支付：没有沙盒，接之前先确认商户号与 API 证书齐备
INSERT INTO `vh_pay_channel` (`id`, `channel`, `cfg_key`, `cfg_value`, `label`, `description`, `value_type`, `sort`)
VALUES (2111600000000000201, 'wechat', 'enabled', '0', '启用微信支付', '微信支付无沙盒，启用前确认证书与密钥已配齐', 'boolean', 1),
       (2111600000000000202, 'wechat', 'appid', '', '应用 APPID', '公众号 / 移动应用的 APPID', 'string', 2),
       (2111600000000000203, 'wechat', 'mch_id', '', '商户号', '微信支付商户号（MCHID）', 'string', 3),
       (2111600000000000204, 'wechat', 'api_v3_key', '', 'APIv3 密钥', '32 位，用于回调解密', 'secret', 4),
       (2111600000000000205, 'wechat', 'private_key', '', '商户 API 证书私钥', 'apiclient_key.pem 里的私钥，用于请求签名', 'secret', 5),
       (2111600000000000206, 'wechat', 'serial_no', '', '证书序列号', '商户 API 证书序列号', 'secret', 6),
       (2111600000000000209, 'wechat', 'public_key_id', '', '微信支付公钥 ID', 'PUB_KEY_ID_ 开头，商户平台 API 安全页申请', 'string', 9),
       (2111600000000000210, 'wechat', 'public_key', '', '微信支付公钥', '商户平台下载的公钥文件（wxp_pub.pem）完整内容', 'secret', 10),
       (2111600000000000211, 'alipay', 'login_redirect_uri', '', '支付宝登录回调地址', '形如 https://<前端域名>/api/auth/alipay/callback，需与支付宝开放平台配置一致', 'string', 11),
       (2111600000000000207, 'wechat', 'notify_url', 'https://lynvora.virtheart.com/api/pay/wechat/notify', '异步回调地址', '公网可达的完整地址', 'string', 7),
       (2111600000000000208, 'wechat', 'return_url', 'https://lynvora.virtheart.com/benefits', '支付后回跳地址', '前端轮询订单状态的落点', 'string', 8);

DROP TABLE IF EXISTS `vh_notification`;

CREATE TABLE `vh_notification`
(
    `id`          bigint       NOT NULL COMMENT 'ID',
    `user_id`     bigint       NOT NULL COMMENT '收件人',
    `type`        varchar(16)  NOT NULL COMMENT 'deadline 截止 / membership 会员 / credit 额度 / system 系统',
    `title`       varchar(128) NOT NULL COMMENT '标题',
    `content`     varchar(500) NOT NULL COMMENT '正文',
    `href`        varchar(255)          DEFAULT NULL COMMENT '点击跳转的前端路径，如 /progress',
    `biz_key`     varchar(64)           DEFAULT NULL COMMENT '业务去重键：同一事件只发一次，如 deadline:岗位id:截止日',
    `is_read`     tinyint      NOT NULL DEFAULT '0' COMMENT '0未读 1已读；列名不用 read：MySQL 保留字，裸拼进 SQL 必炸',
    `create_time` datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`     tinyint      NOT NULL DEFAULT '0' COMMENT '逻辑删除：0正常 1已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_vh_notification_biz` (`user_id`, `biz_key`),
    KEY `idx_vh_notification_user` (`user_id`, `create_time`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='站内通知：biz_key 唯一键保证同一业务事件不重复打扰';

-- 站点通用配置：提前几天开始提醒投递截止
INSERT INTO `vh_config` (`id`, `cfg_key`, `cfg_value`, `cfg_group`, `label`, `description`, `value_type`, `sort`)
VALUES (2111500000000000121, 'site.deadline_remind_days', '3', 'site', '截止提醒提前天数', '投递截止前几天开始提醒，只提醒投递过该岗位的人', 'number', 1);

-- Agent 额度：新人赠送的开关与数量都在这里控制，禁用后前台不展示、后端也不发放
INSERT INTO `vh_config` (`id`, `cfg_key`, `cfg_value`, `cfg_group`, `label`, `description`, `value_type`, `sort`)
VALUES (2111500000000000131, 'credit.welcome_enabled', '0', 'credit', '启用新人赠送', '关闭后不再给新账号发放赠送额度，前台相应说明一并隐藏。开启前先确认获客成本', 'boolean', 1),
       (2111500000000000132, 'credit.welcome_amount', '200', 'credit', '新人赠送数量', '每个新账号首次访问额度时自动到账的 Credits', 'number', 2);

-- 会员续订：到期前几天开始提醒（只提醒开了自动续订的人）
INSERT INTO `vh_config` (`id`, `cfg_key`, `cfg_value`, `cfg_group`, `label`, `description`, `value_type`, `sort`)
VALUES (2111500000000000141, 'membership.renew_remind_days', '7', 'membership', '续订提醒提前天数', '会员到期前几天发提醒，仅对开启了自动续订的用户生效', 'number', 1);


-- 短信发送记录：风控审计与后台查询的依据
DROP TABLE IF EXISTS `vh_sms_log`;
CREATE TABLE `vh_sms_log`
(
    `id`            bigint       NOT NULL COMMENT 'ID',
    `phone`         varchar(20)  NOT NULL COMMENT '接收手机号',
    `scene`         varchar(32)  NOT NULL COMMENT '场景：login/bind/unbind/password_reset等',
    `template_code` varchar(32)  NOT NULL COMMENT '模板CODE',
    `ip`            varchar(45)           DEFAULT NULL COMMENT '发起请求的IP',
    `user_id`       bigint                DEFAULT NULL COMMENT '关联用户（登录后场景才有）',
    `success`       tinyint      NOT NULL DEFAULT '0' COMMENT '发送结果：1成功 0失败',
    `error_msg`     varchar(255)          DEFAULT NULL COMMENT '失败原因',
    `create_time`   datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发送时间',
    PRIMARY KEY (`id`),
    KEY `idx_sms_phone_time` (`phone`, `create_time`),
    KEY `idx_sms_ip_time` (`ip`, `create_time`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='短信发送记录';

-- 短信黑名单：触发风控自动拉黑 + 管理员手动拉黑/解除
DROP TABLE IF EXISTS `vh_sms_blacklist`;
CREATE TABLE `vh_sms_blacklist`
(
    `id`          bigint       NOT NULL COMMENT 'ID',
    `target_type` varchar(8)   NOT NULL COMMENT '黑名单类型：phone / ip',
    `target`      varchar(45)  NOT NULL COMMENT '手机号或IP',
    `reason`      varchar(255)          DEFAULT NULL COMMENT '拉黑原因',
    `created_by`  varchar(8)   NOT NULL DEFAULT 'auto' COMMENT '来源：auto 风控自动 / admin 管理员手动',
    `expire_at`   datetime     NOT NULL COMMENT '解封时间；到期自动失效',
    `create_time` datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '拉黑时间',
    PRIMARY KEY (`id`),
    KEY `idx_black_target` (`target_type`, `target`, `expire_at`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='短信黑名单';

-- 短信通道（阿里云）与风控参数：全部后台可改，改完下一封生效
INSERT INTO `vh_config` (`id`, `cfg_key`, `cfg_value`, `cfg_group`, `label`, `description`, `value_type`, `sort`)
VALUES (2111500000000000301, 'sms.enabled', '0', 'sms', '启用短信通道', '关闭后所有短信验证码接口给出明确提示', 'boolean', 1),
       (2111500000000000302, 'sms.access_key_id', '', 'sms', 'AccessKey ID', '阿里云 RAM 账号的 AccessKey ID', 'secret', 2),
       (2111500000000000303, 'sms.access_key_secret', '', 'sms', 'AccessKey Secret', '阿里云 RAM 账号的 AccessKey Secret', 'secret', 3),
       (2111500000000000304, 'sms.sign_name', '贵州云轻软网络科技', 'sms', '短信签名名称', '已报备的签名', 'string', 4),
       (2111500000000000305, 'sms.template_code_login', 'SMS_477420019', 'sms', '登录/身份验证模板', '您的验证码：${code}，您正在进行身份验证', 'string', 5),
       (2111500000000000306, 'sms.template_code_bind', 'SMS_310290043', 'sms', '绑定/通用验证码模板', '您的验证码为：${code}，请勿泄露于他人', 'string', 6),
       (2111500000000000307, 'sms.template_code_reset', 'SMS_477360021', 'sms', '密码重置模板', '您的动态码为：${code}，您正在进行密码重置操作', 'string', 7),
       (2111500000000000308, 'sms.code_ttl_seconds', '300', 'sms', '验证码有效期（秒）', '超过有效期验证码作废', 'number', 8),
       (2111500000000000309, 'sms.send_interval_seconds', '60', 'sms', '同手机号发送间隔（秒）', '两次发送之间的最小间隔', 'number', 9),
       (2111500000000000310, 'sms.phone_hourly_limit', '5', 'sms', '单手机号每小时上限', '超限拒绝发送', 'number', 10),
       (2111500000000000311, 'sms.phone_daily_limit', '10', 'sms', '单手机号每天上限', '超限拒绝发送', 'number', 11),
       (2111500000000000312, 'sms.ip_hourly_limit', '20', 'sms', '单IP每小时上限', '同一 IP 的发送总量限制，防批量攻击', 'number', 12),
       (2111500000000000313, 'sms.ip_daily_limit', '50', 'sms', '单IP每天上限', '同一 IP 的每日发送总量限制', 'number', 13),
       (2111500000000000314, 'sms.blacklist_trigger_count', '3', 'sms', '自动拉黑触发次数', '被风控拒绝达到该次数后自动拉黑', 'number', 14),
       (2111500000000000315, 'sms.blacklist_hours', '24', 'sms', '自动拉黑时长（小时）', '拉黑后等待该时长自动解封', 'number', 15),
       (2111500000000000321, 'sms.fail_lock_threshold', '5', 'sms', '验证码错误锁定次数', '同一手机号连续校验失败达到该次数后锁定，防暴力猜码', 'number', 16),
       (2111500000000000316, 'auth.method.wechat', '1', 'auth', '微信扫码登录', '关闭后登录页不展示微信入口', 'boolean', 1),
       (2111500000000000317, 'auth.method.alipay', '0', 'auth', '支付宝登录', '需同时配好支付宝登录回调', 'boolean', 2),
       (2111500000000000318, 'auth.method.email_code', '0', 'auth', '邮箱验证码登录', '依赖 SMTP 配置；邮件开关打开后再启用', 'boolean', 3),
       (2111500000000000319, 'auth.method.phone_code', '0', 'auth', '手机号验证码登录', '需先启用并配置短信通道', 'boolean', 4),
       (2111500000000000320, 'auth.method.password', '1', 'auth', '密码登录', '支持账号/手机号/邮箱 + 密码；管理员与初始账号靠它登录', 'boolean', 5);


-- LLM 模型配置：调度与计价的核心。api_key 直接存模型行上（一期一把钥匙一个模型），
-- 价格单位为 元/百万tokens，Credits 换算：1 元 = 100 Credits。
DROP TABLE IF EXISTS `vh_llm_model`;
CREATE TABLE `vh_llm_model`
(
    `id`                bigint       NOT NULL COMMENT 'ID',
    `provider`          varchar(32)  NOT NULL COMMENT '供应商：deepseek 等',
    `model_code`        varchar(64)  NOT NULL COMMENT '调用时的模型ID，如 deepseek-flash',
    `display_name`      varchar(64)  NOT NULL COMMENT '界面展示名',
    `base_url`          varchar(255) NOT NULL COMMENT 'OpenAI 兼容 BASE URL',
    `api_key`           varchar(255) NOT NULL COMMENT 'API Key（后台脱敏展示）',
    `priority`          int          NOT NULL DEFAULT '1' COMMENT '优先级，数字小优先',
    `max_concurrency`   int          NOT NULL DEFAULT '10' COMMENT '最大并发',
    `status`            tinyint      NOT NULL DEFAULT '1' COMMENT '状态：1启用 0停用',
    `enable_thinking`   tinyint      NOT NULL DEFAULT '1' COMMENT '思考模式：1跟随模型默认 0关闭',
    `input_price`       decimal(10, 2) NOT NULL DEFAULT '0.00' COMMENT '输入价格 元/百万tokens（供应商成本）',
    `output_price`      decimal(10, 2) NOT NULL DEFAULT '0.00' COMMENT '输出价格 元/百万tokens（供应商成本）',
    `credit_input`      decimal(10, 2)          DEFAULT NULL COMMENT '售出价 输入Credits/百万tokens；NULL=按成本透传',
    `credit_output`     decimal(10, 2)          DEFAULT NULL COMMENT '售出价 输出Credits/百万tokens；NULL=按成本透传',
    `remark`            varchar(255)          DEFAULT NULL COMMENT '备注',
    `deleted`           tinyint      NOT NULL DEFAULT '0' COMMENT '逻辑删除',
    `create_time`       datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`       datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='LLM 模型配置';

-- 初始模型行：结构与价格先落库，api_key 留空、status=0（停用）。
-- 这样新库建好即有一条可编辑的配置，AI 会话不会因为「一条候选都没有」而在路由层报错；
-- 运维在后台填入 Key、把状态改成启用后，LlmModelCatalog 下一次调用就会选中它（候选集不缓存）。
-- 价格口径：元/百万 tokens 是供应商成本，credits 是售出价（1 元 = 100 Credits）。
INSERT INTO `vh_llm_model` (`id`, `provider`, `model_code`, `display_name`, `base_url`, `api_key`,
                            `priority`, `max_concurrency`, `status`, `enable_thinking`,
                            `input_price`, `output_price`, `credit_input`, `credit_output`, `remark`)
VALUES (2111522100000000001, 'deepseek', 'deepseek-flash', 'DeepSeek Flash', 'https://api.deepseek.com', '',
        1, 2500, 0, 1, 2.00, 8.00, 400.00, 1600.00,
        '价格按高峰档：输入 2 元 / 输出 8 元 每百万 tokens；填入 API Key 后把状态改为启用');

-- Agent 会话：一个用户多轮对话的容器
DROP TABLE IF EXISTS `vh_agent_conversation`;
CREATE TABLE `vh_agent_conversation`
(
    `id`              bigint       NOT NULL COMMENT 'ID',
    `user_id`         bigint       NOT NULL COMMENT '所属用户',
    `title`           varchar(128) NOT NULL COMMENT '会话标题，默认取首条消息截断',
    `model_id`        bigint                DEFAULT NULL COMMENT '会话指定的模型；NULL=用系统默认（priority 最高）',
    `last_message_at` datetime              DEFAULT NULL COMMENT '最后一条消息时间，会话列表排序用',
    `deleted`         tinyint      NOT NULL DEFAULT '0' COMMENT '逻辑删除',
    `create_time`     datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`     datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_conv_user` (`user_id`, `deleted`, `last_message_at`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='Agent 会话';

-- Agent 消息：也是用量账单的事实源（每条 assistant 消息带 tokens 快照与扣费）
DROP TABLE IF EXISTS `vh_agent_message`;
CREATE TABLE `vh_agent_message`
(
    `id`              bigint        NOT NULL COMMENT 'ID',
    `conversation_id` bigint        NOT NULL COMMENT '所属会话',
    `user_id`         bigint        NOT NULL COMMENT '所属用户（冗余，便于按用户聚合）',
    `seq`             int           NOT NULL COMMENT '会话内序号，从 1 递增',
    `role`            varchar(16)   NOT NULL COMMENT '角色：user / assistant',
    `content`         mediumtext             COMMENT '消息内容',
    `reasoning`       mediumtext             COMMENT '思考链（reasoning_content），assistant 专用',
    `ui_payload`      mediumtext             COMMENT 'A2UI 卡片 surface（JSON），用于历史回看',
    `model_code`      varchar(64)            DEFAULT NULL COMMENT '生成该消息的模型快照（assistant 专用）',
    `input_tokens`    int                    DEFAULT NULL COMMENT '输入 tokens',
    `output_tokens`   int                    DEFAULT NULL COMMENT '输出 tokens',
    `latency_ms`      int                    DEFAULT NULL COMMENT '首字到最后耗时',
    `credits`         int                    DEFAULT NULL COMMENT '本条消耗的 Credits（assistant 专用）',
    `credit_input`    decimal(10, 2)         DEFAULT NULL COMMENT '计价快照：售出输入价 Credits/百万tokens',
    `credit_output`   decimal(10, 2)         DEFAULT NULL COMMENT '计价快照：售出输出价 Credits/百万tokens',
    `cost_yuan`       decimal(12, 4)         DEFAULT NULL COMMENT '计价快照：本条供应商成本（元）',
    `create_time`     datetime      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_msg_conv` (`conversation_id`, `seq`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='Agent 消息（含用量与扣费快照）';

SET FOREIGN_KEY_CHECKS = 1;
