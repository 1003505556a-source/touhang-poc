SET NAMES utf8mb4;

INSERT INTO `sys_config` (
    `config_id`, `tenant_id`, `config_name`, `config_key`, `config_value`,
    `config_type`, `create_dept`, `create_by`, `create_time`, `update_by`,
    `update_time`, `remark`
)
SELECT
    2089000000000000001, '000000', '财报文档意图识别模型',
    'financial.report.intentModel', 'qwen3.5-27b', 'N',
    103, 1, NOW(), NULL, NULL,
    '仅用于区分财报分析、普通文档问答和一般对话'
WHERE NOT EXISTS (
    SELECT 1 FROM `sys_config`
    WHERE `tenant_id` = '000000'
      AND `config_key` = 'financial.report.intentModel'
);
