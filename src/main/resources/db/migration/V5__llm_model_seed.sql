-- 模型行补齐（幂等）。
--
-- V1 基线里本来就有 DeepSeek 这一行，但 baseline-on-migrate 对「已有库」是整段跳过 V1：
-- 线上/开发库接进来时 vh_llm_model 是空的，AI 会话直接不可用（模型清单返回空，
-- /agent/chat 报「模型暂时不可用」）。V2/V3/V4 都是增量，没有覆盖这张表的种子。
--
-- 新库走 V1 时这一行已经插过，INSERT IGNORE 后无操作；老库在这里补上。
-- 密钥与启用状态故意留空/停用——密钥不进迁移文件，按 vh_secrets.local.sql
-- （或后台「系统设置」）回填后把 status 改成 1。
INSERT IGNORE INTO `vh_llm_model` (`id`, `provider`, `model_code`, `display_name`, `base_url`, `api_key`,
                            `priority`, `max_concurrency`, `status`, `enable_thinking`,
                            `input_price`, `output_price`, `credit_input`, `credit_output`, `remark`)
VALUES (2111522100000000001, 'deepseek', 'deepseek-flash', 'DeepSeek Flash', 'https://api.deepseek.com', '',
        1, 2500, 0, 1, 2.00, 8.00, 400.00, 1600.00,
        '价格按高峰档：输入 2 元 / 输出 8 元 每百万 tokens；填入 API Key 后把状态改为启用');
