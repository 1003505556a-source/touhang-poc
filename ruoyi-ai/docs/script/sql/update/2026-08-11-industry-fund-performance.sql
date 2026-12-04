-- RuoYi 聊天框模型切换：Qwen3.5 默认，DeepSeek 下拉可选。
-- 真正的 API Key 只配置在 Python 服务 .env 中，数据库不保存供应商密钥。

-- 显式固定连接字符集，避免中文模型说明被按 latin1 写入后显示为乱码。
SET NAMES utf8mb4;

UPDATE `chat_model`
SET `model_show` = 'N', `update_time` = NOW()
WHERE `category` = 'chat'
  AND `model_name` NOT IN ('qwen3.5-122b-a10b', 'deepseek-v4-flash');

INSERT INTO `chat_model` (
    `id`, `category`, `model_name`, `provider_code`, `model_describe`,
    `model_dimension`, `model_show`, `api_host`, `api_key`, `create_dept`,
    `create_by`, `create_time`, `update_by`, `update_time`, `remark`, `tenant_id`
) VALUES (
    2088000000000000001, 'chat', 'qwen3.5-122b-a10b', 'qianwen',
    'Qwen3.5-122B-A10B', NULL, 'Y', 'http://127.0.0.1:8000',
    'PYTHON_MODEL_GATEWAY', 103, 1, NOW(), 1, NOW(),
    '默认聊天与财报分析模型；实际推理由 Python 模型网关调用', 0
) ON DUPLICATE KEY UPDATE
    `provider_code` = VALUES(`provider_code`),
    `model_describe` = VALUES(`model_describe`),
    `model_show` = 'Y',
    `api_host` = VALUES(`api_host`),
    `api_key` = VALUES(`api_key`),
    `update_time` = NOW(),
    `remark` = VALUES(`remark`);

UPDATE `chat_model`
SET `model_show` = 'Y',
    `api_host` = 'http://127.0.0.1:8000',
    `api_key` = 'PYTHON_MODEL_GATEWAY',
    `update_time` = NOW(),
    `remark` = 'DeepSeek 下拉可选项；实际推理由 Python 模型网关调用'
WHERE `category` = 'chat'
  AND `model_name` = 'deepseek-v4-flash';
