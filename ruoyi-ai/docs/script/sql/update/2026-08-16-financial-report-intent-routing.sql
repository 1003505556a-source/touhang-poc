-- 聊天文档意图识别固定模型。Prompt 内容由“财报分析 Prompt 管理”中的
-- “意图路由”类型动态维护；财报正式分析仍使用聊天窗口当前选择的模型。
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

UPDATE `sys_config`
SET `config_name` = '财报文档意图识别模型',
    `config_value` = COALESCE(NULLIF(`config_value`, ''), 'qwen3.5-27b'),
    `update_time` = NOW(),
    `remark` = '仅用于区分财报分析、普通文档问答和一般对话'
WHERE `tenant_id` = '000000'
  AND `config_key` = 'financial.report.intentModel';
