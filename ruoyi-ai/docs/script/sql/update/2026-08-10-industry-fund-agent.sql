-- 产业基金智能填单智能体初始化（可重复执行）

CREATE TABLE IF NOT EXISTS `agent_info` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '智能体ID',
  `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户ID',
  `agent_name` varchar(200) NOT NULL COMMENT '智能体名称',
  `agent_describe` varchar(500) DEFAULT NULL COMMENT '智能体描述',
  `agent_show` varchar(255) DEFAULT NULL COMMENT '展示图标/头像URL',
  `model_id` bigint NOT NULL COMMENT '绑定的聊天模型ID',
  `enable_thinking` char(1) DEFAULT '0' COMMENT '是否启用深度思考',
  `system_prompt` text COMMENT '系统提示词',
  `mcp_tool_ids` varchar(1024) DEFAULT NULL COMMENT 'MCP工具ID列表',
  `skill_names` varchar(1024) DEFAULT NULL COMMENT '技能名列表',
  `knowledge_ids` varchar(1024) DEFAULT NULL COMMENT '知识库ID列表',
  `status` char(1) DEFAULT '0' COMMENT '状态：0正常 1停用',
  `remark` varchar(500) DEFAULT NULL COMMENT '备注',
  `create_dept` bigint DEFAULT NULL,
  `create_by` bigint DEFAULT NULL,
  `create_time` datetime DEFAULT NULL,
  `update_by` bigint DEFAULT NULL,
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_agent_tenant_id` (`tenant_id`),
  KEY `idx_agent_model_id` (`model_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能体信息表';

INSERT INTO `agent_info` (
  `id`, `tenant_id`, `agent_name`, `agent_describe`, `model_id`,
  `enable_thinking`, `system_prompt`, `mcp_tool_ids`, `skill_names`,
  `knowledge_ids`, `status`, `remark`, `create_dept`, `create_by`,
  `create_time`, `update_by`, `update_time`
)
SELECT
  2086700000000000001, 0, '产业基金智能填单智能体',
  '基于项目材料和客户知识库提取产业基金表单字段，返回结构化字段、证据和置信度',
  cm.id, '0',
  '你是严谨的产业基金投资项目填单智能体。只能根据提供的项目材料、知识库证据和候选码值提取字段，不得编造。输出必须是合法JSON；每个字段需包含fieldCode、value、confidence、reason和evidence。遇到跨文件冲突时优先采用正式协议、最新有效文件和明确日期较新的证据，并降低置信度、说明冲突。无法确认的字段不要猜测。',
  '[]', '[]', '[]', '0', '产业基金智能填单专用智能体', 103, 1, NOW(), 1, NOW()
FROM `chat_model` cm
WHERE cm.category = 'chat'
ORDER BY (cm.model_name = 'qwen3.5-27b') DESC, cm.update_time DESC
LIMIT 1
ON DUPLICATE KEY UPDATE
  `model_id` = VALUES(`model_id`),
  `agent_name` = VALUES(`agent_name`),
  `agent_describe` = VALUES(`agent_describe`),
  `system_prompt` = VALUES(`system_prompt`),
  `status` = '0',
  `update_time` = NOW();

UPDATE `sys_config`
SET `config_value` = '2086700000000000001', `update_time` = NOW()
WHERE `config_key` = 'industry.fund.agentId';
