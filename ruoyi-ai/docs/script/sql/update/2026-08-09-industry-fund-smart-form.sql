-- 产业基金智能填单（第一阶段）

CREATE TABLE IF NOT EXISTS `industry_fund_form_draft` (
  `id` bigint NOT NULL COMMENT '草稿ID',
  `tenant_id` varchar(20) NOT NULL DEFAULT '000000' COMMENT '租户编号',
  `form_code` varchar(64) NOT NULL DEFAULT 'project' COMMENT '表单编码',
  `form_version` varchar(32) NOT NULL DEFAULT 'v1' COMMENT '表单版本',
  `project_name` varchar(255) NOT NULL COMMENT '项目名称',
  `project_knowledge_id` bigint NULL COMMENT '项目材料专属知识库ID',
  `status` varchar(32) NOT NULL DEFAULT 'DRAFT' COMMENT '草稿状态',
  `form_data_json` longtext NULL COMMENT '表单数据JSON',
  `source_details_json` longtext NULL COMMENT '原始details包装数据',
  `create_dept` bigint NULL,
  `create_by` bigint NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by` bigint NULL,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `del_flag` char(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_industry_draft_tenant_status` (`tenant_id`, `status`),
  KEY `idx_industry_draft_project` (`tenant_id`, `project_name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='产业基金填单草稿';

CREATE TABLE IF NOT EXISTS `industry_fund_material` (
  `id` bigint NOT NULL COMMENT '材料ID',
  `tenant_id` varchar(20) NOT NULL DEFAULT '000000' COMMENT '租户编号',
  `draft_id` bigint NOT NULL COMMENT '草稿ID',
  `oss_id` bigint NOT NULL COMMENT 'OSS文件ID',
  `knowledge_id` bigint NULL COMMENT '项目材料知识库ID',
  `knowledge_attach_id` bigint NULL COMMENT '知识库附件ID',
  `doc_id` varchar(64) NULL COMMENT '向量文档ID',
  `file_name` varchar(500) NOT NULL COMMENT '文件名',
  `file_type` varchar(32) NOT NULL COMMENT '文件类型',
  `file_size` bigint NULL COMMENT '文件大小',
  `file_hash` varchar(64) NULL COMMENT 'SHA-256',
  `parsed_content` longtext NULL COMMENT '文件直接解析正文（不经过知识库）',
  `parse_status` varchar(32) NOT NULL DEFAULT 'WAITING',
  `parse_progress` int NOT NULL DEFAULT 0,
  `parse_error` varchar(1000) NULL,
  `create_dept` bigint NULL,
  `create_by` bigint NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by` bigint NULL,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_industry_material_hash` (`tenant_id`, `draft_id`, `file_hash`),
  KEY `idx_industry_material_draft` (`tenant_id`, `draft_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='产业基金识别材料';

CREATE TABLE IF NOT EXISTS `industry_fund_recognition_task` (
  `id` bigint NOT NULL COMMENT '任务ID',
  `tenant_id` varchar(20) NOT NULL DEFAULT '000000' COMMENT '租户编号',
  `draft_id` bigint NOT NULL COMMENT '草稿ID',
  `agent_id` bigint NULL COMMENT '智能体ID',
  `workflow_runtime_id` varchar(64) NULL COMMENT '工作流运行ID',
  `status` varchar(32) NOT NULL DEFAULT 'WAITING',
  `progress` int NOT NULL DEFAULT 0,
  `current_stage` varchar(64) NULL,
  `success_file_count` int NOT NULL DEFAULT 0,
  `failed_file_count` int NOT NULL DEFAULT 0,
  `prompt_tokens` bigint NOT NULL DEFAULT 0,
  `completion_tokens` bigint NOT NULL DEFAULT 0,
  `retrieval_duration_ms` bigint NULL COMMENT '检索耗时(ms)',
  `llm_duration_ms` bigint NULL COMMENT '模型调用耗时(ms)',
  `validation_duration_ms` bigint NULL COMMENT '校验入库耗时(ms)',
  `total_duration_ms` bigint NULL COMMENT '任务总耗时(ms)',
  `evidence_count` int NULL COMMENT '送入模型的事实证据数',
  `retry_count` int NOT NULL DEFAULT 0 COMMENT '模型网络重试次数',
  `started_at` datetime NULL,
  `finished_at` datetime NULL,
  `error_message` varchar(1000) NULL,
  `create_dept` bigint NULL,
  `create_by` bigint NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by` bigint NULL,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_industry_task_draft` (`tenant_id`, `draft_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='产业基金智能识别任务';

CREATE TABLE IF NOT EXISTS `industry_fund_field_suggestion` (
  `id` bigint NOT NULL COMMENT '建议ID',
  `tenant_id` varchar(20) NOT NULL DEFAULT '000000' COMMENT '租户编号',
  `task_id` bigint NOT NULL COMMENT '任务ID',
  `draft_id` bigint NOT NULL COMMENT '草稿ID',
  `field_code` varchar(128) NOT NULL COMMENT '字段编码',
  `source_expression` varchar(255) NULL COMMENT '材料中的字段原文名称、标签或表头',
  `current_value_json` text NULL,
  `suggested_value_json` text NULL,
  `display_value` varchar(1000) NULL,
  `confidence` decimal(6,5) NULL,
  `confidence_level` varchar(16) NULL,
  `status` varchar(32) NOT NULL DEFAULT 'SUGGESTED',
  `reasoning_summary` varchar(2000) NULL,
  `evidence_json` longtext NULL,
  `validation_message` varchar(1000) NULL,
  `create_dept` bigint NULL,
  `create_by` bigint NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by` bigint NULL,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_industry_suggestion_field` (`tenant_id`, `task_id`, `field_code`),
  KEY `idx_industry_suggestion_draft` (`tenant_id`, `draft_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='产业基金字段识别建议';

CREATE TABLE IF NOT EXISTS `industry_fund_option` (
  `id` bigint NOT NULL COMMENT '码值ID',
  `tenant_id` varchar(20) NOT NULL DEFAULT '000000' COMMENT '租户编号',
  `field_code` varchar(128) NOT NULL COMMENT '表单字段',
  `option_value` varchar(255) NOT NULL COMMENT '保存值ID/Code',
  `option_label` varchar(500) NOT NULL COMMENT '显示名称',
  `aliases` varchar(1000) NULL COMMENT '匹配别名',
  `parent_value` varchar(255) NULL COMMENT '父级码值',
  `sort_order` int NOT NULL DEFAULT 0,
  `status` char(1) NOT NULL DEFAULT '0' COMMENT '0启用 1停用',
  `create_dept` bigint NULL, `create_by` bigint NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by` bigint NULL, `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `del_flag` char(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_industry_option_field` (`tenant_id`, `field_code`, `status`),
  KEY `idx_industry_option_value` (`tenant_id`, `field_code`, `option_value`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='产业基金表单码值';

-- 菜单与按钮权限。使用固定业务ID，便于多环境重复执行。
INSERT IGNORE INTO `sys_menu` VALUES
(19000, '产业基金', 0, 20, 'industry-fund', '', '', 1, 0, 'M', '0', '0', '', 'tabler:building-bank', 103, 1, NOW(), NULL, NULL, '产业基金智能应用'),
(19001, '智能填单', 19000, 1, 'smart-form', 'industry-fund/draft/index', '', 1, 0, 'C', '0', '0', 'industry:fund:list', 'tabler:file-ai', 103, 1, NOW(), NULL, NULL, '产业基金智能填单'),
(19002, '填单查询', 19001, 1, '#', '', '', 1, 0, 'F', '0', '0', 'industry:fund:query', '#', 103, 1, NOW(), NULL, NULL, ''),
(19003, '填单新增', 19001, 2, '#', '', '', 1, 0, 'F', '0', '0', 'industry:fund:add', '#', 103, 1, NOW(), NULL, NULL, ''),
(19004, '填单修改', 19001, 3, '#', '', '', 1, 0, 'F', '0', '0', 'industry:fund:edit', '#', 103, 1, NOW(), NULL, NULL, ''),
(19005, '填单删除', 19001, 4, '#', '', '', 1, 0, 'F', '0', '0', 'industry:fund:remove', '#', 103, 1, NOW(), NULL, NULL, ''),
(19006, '智能识别', 19001, 5, '#', '', '', 1, 0, 'F', '0', '0', 'industry:fund:recognize', '#', 103, 1, NOW(), NULL, NULL, ''),
(19007, '填单导出', 19001, 6, '#', '', '', 1, 0, 'F', '0', '0', 'industry:fund:export', '#', 103, 1, NOW(), NULL, NULL, ''),
(19008, '填单详情', 19000, 2, 'smart-form/edit/:id', 'industry-fund/form/index', '', 1, 1, 'C', '0', '0', 'industry:fund:query', '#', 103, 1, NOW(), NULL, NULL, '/industry-fund/smart-form');

-- INSERT IGNORE 不会更新已有菜单；强制将参数化详情路由设为隐藏，避免用户直接点击 :id 占位路由。
UPDATE `sys_menu`
SET `visible` = '1', `status` = '0', `path` = 'smart-form/edit/:id',
    `component` = 'industry-fund/form/index', `update_time` = NOW()
WHERE `menu_id` = 19008;

INSERT IGNORE INTO `sys_menu` VALUES
(19009, '码值维护', 19000, 3, 'options', 'industry-fund/options/index', '', 1, 0, 'C', '0', '0', 'industry:fund:edit', 'tabler:list-details', 103, 1, NOW(), NULL, NULL, '产业基金表单下拉码值维护');

-- 智能识别运行参数。请在管理页面将空值替换为实际的模型名称和智能体ID。
INSERT INTO `sys_config`
(`config_id`, `tenant_id`, `config_name`, `config_key`, `config_value`, `config_type`, `create_dept`, `create_by`, `create_time`, `update_by`, `update_time`, `remark`)
SELECT 19010, '000000', '产业基金-嵌入模型', 'industry.fund.embeddingModel', '', 'N', 103, 1, NOW(), NULL, NULL, '填写已启用的Embedding模型名称'
WHERE NOT EXISTS (SELECT 1 FROM `sys_config` WHERE `tenant_id`='000000' AND `config_key`='industry.fund.embeddingModel');
INSERT INTO `sys_config`
(`config_id`, `tenant_id`, `config_name`, `config_key`, `config_value`, `config_type`, `create_dept`, `create_by`, `create_time`, `update_by`, `update_time`, `remark`)
SELECT 19011, '000000', '产业基金-向量库', 'industry.fund.vectorStore', 'milvus', 'N', 103, 1, NOW(), NULL, NULL, '项目材料向量库'
WHERE NOT EXISTS (SELECT 1 FROM `sys_config` WHERE `tenant_id`='000000' AND `config_key`='industry.fund.vectorStore');
INSERT INTO `sys_config`
(`config_id`, `tenant_id`, `config_name`, `config_key`, `config_value`, `config_type`, `create_dept`, `create_by`, `create_time`, `update_by`, `update_time`, `remark`)
SELECT 19012, '000000', '产业基金-智能体ID', 'industry.fund.agentId', '', 'N', 103, 1, NOW(), NULL, NULL, '填写已启用且已绑定Chat模型的智能体ID'
WHERE NOT EXISTS (SELECT 1 FROM `sys_config` WHERE `tenant_id`='000000' AND `config_key`='industry.fund.agentId');
INSERT INTO `sys_config`
(`config_id`, `tenant_id`, `config_name`, `config_key`, `config_value`, `config_type`, `create_dept`, `create_by`, `create_time`, `update_by`, `update_time`, `remark`)
SELECT 19013, '000000', '产业基金-视觉模型', 'industry.fund.visionModel', '', 'N', 103, 1, NOW(), NULL, NULL, '用于扫描PDF与图片OCR的多模态Chat模型'
WHERE NOT EXISTS (SELECT 1 FROM `sys_config` WHERE `tenant_id`='000000' AND `config_key`='industry.fund.visionModel');

-- AI Flow 组件与标准模板：输入草稿ID，输出识别任务及字段建议JSON。
INSERT IGNORE INTO `t_workflow_component`
(`id`,`uuid`,`name`,`title`,`remark`,`display_order`,`is_enable`,`create_time`,`update_time`,`is_deleted`,`tenant_id`)
VALUES (19020,'ifundrecognitioncomponent000001','IndustryFundRecognition','产业基金智能填单','项目材料RAG、客户知识库检索、字段抽取与证据返回',60,1,NOW(),NOW(),0,'000000');

INSERT IGNORE INTO `t_workflow`
(`id`,`uuid`,`title`,`user_id`,`is_public`,`is_enable`,`create_time`,`update_time`,`remark`,`is_deleted`,`tenant_id`)
VALUES (19020,'ifundstandardworkflow0000000001','产业基金智能填单标准流程',1,1,1,NOW(),NOW(),'开始-项目材料识别-字段建议-结束',0,'000000');

INSERT IGNORE INTO `t_workflow_node`
(`id`,`uuid`,`workflow_id`,`workflow_component_id`,`user_id`,`title`,`remark`,`input_config`,`node_config`,`position_x`,`position_y`,`create_time`,`update_time`,`is_deleted`,`tenant_id`)
VALUES
(19021,'ifundstartnode00000000000000001',19020,17,1,'开始','输入产业基金草稿ID','{"ref_inputs":[],"user_inputs":[{"name":"draftId","type":1,"uuid":"ifunddraftinput000000000000001","title":"草稿ID","required":true,"max_length":32}]}','{}',0,0,NOW(),NOW(),0,'000000'),
(19022,'ifundrecognitionnode00000000001',19020,19020,1,'产业基金智能填单','等待RAG与Agent识别完成','{"ref_inputs":[],"user_inputs":[]}','{"timeout_seconds":600}',320,0,NOW(),NOW(),0,'000000'),
(19023,'ifundendnode0000000000000000001',19020,18,1,'结束','输出任务及字段建议','{"ref_inputs":[],"user_inputs":[]}','{"result":""}',640,0,NOW(),NOW(),0,'000000');

INSERT IGNORE INTO `t_workflow_edge`
(`id`,`uuid`,`workflow_id`,`source_node_uuid`,`source_handle`,`target_node_uuid`,`create_time`,`update_time`,`is_deleted`,`tenant_id`)
VALUES
(19021,'ifundedge0000000000000000000001',19020,'ifundstartnode00000000000000001','','ifundrecognitionnode00000000001',NOW(),NOW(),0,'000000'),
(19022,'ifundedge0000000000000000000002',19020,'ifundrecognitionnode00000000001','','ifundendnode0000000000000000001',NOW(),NOW(),0,'000000');
