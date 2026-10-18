-- AI 会话联网检索的搜索服务配置。
-- 幂等：已存在的键只更新展示元数据，不会覆盖已配置的 Key（除非值显式给出）。
-- 新环境执行后，在「系统设置 → 搜索服务」里把 search.api_key 换成真实 Key 即可。
INSERT INTO `vh_config` (`id`, `cfg_key`, `cfg_value`, `cfg_group`, `label`, `description`, `value_type`, `sort`)
VALUES (2111800000000000001, 'search.provider', 'deepseek', 'search', '搜索服务提供方',
        '目前支持 deepseek（DeepSeek 网页搜索）；留空或填其它值则回退到必应网页解析', 'string', 1),
       (2111800000000000002, 'search.base_url', 'https://api.deepseek.com', 'search', '搜索 API 地址',
        'DeepSeek 搜索接口的域名，一般不用改', 'string', 2),
       (2111800000000000003, 'search.api_key', NULL, 'search', '搜索 API Key',
        '与模型调用的 Key 分开管理，便于单独计费与轮换；留空表示不修改', 'secret', 3),
       (2111800000000000004, 'search.count', '6', 'search', '单次结果条数',
        '每次搜索返回的网页数，1~50；条数不影响单次计费', 'number', 4)
ON DUPLICATE KEY UPDATE `cfg_group` = VALUES(`cfg_group`),
                        `label` = VALUES(`label`),
                        `description` = VALUES(`description`),
                        `value_type` = VALUES(`value_type`),
                        `sort` = VALUES(`sort`),
                        `cfg_value` = COALESCE(NULLIF(VALUES(`cfg_value`), ''), `cfg_value`);
