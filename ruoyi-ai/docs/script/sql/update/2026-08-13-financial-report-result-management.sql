-- 业务管理——财报分析结果管理
-- 包含结果归档表、左侧菜单和操作权限。可重复执行。

-- 显式声明客户端字符集，避免通过 Docker/MySQL CLI 执行时中文菜单被按 latin1 写入。
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `industry_fund_financial_report` (
  `id` bigint NOT NULL COMMENT '分析结果ID',
  `tenant_id` varchar(20) NOT NULL DEFAULT '000000' COMMENT '租户编号',
  `user_id` bigint NOT NULL COMMENT '发起分析用户ID',
  `session_id` bigint NOT NULL COMMENT '聊天会话ID',
  `upload_id` varchar(64) NOT NULL COMMENT 'Python财报服务上传ID',
  `report_id` varchar(64) NOT NULL COMMENT 'Python财报服务报告ID',
  `file_name` varchar(500) NULL COMMENT '原始财报文件名',
  `model_name` varchar(255) NULL COMMENT '分析模型',
  `company_name` varchar(255) NOT NULL COMMENT '企业名称',
  `report_period` varchar(64) NOT NULL DEFAULT '未披露' COMMENT '报告期',
  `revenue_growth` varchar(128) NOT NULL DEFAULT '未披露' COMMENT '营收同比增速',
  `adjusted_net_profit_growth` varchar(128) NOT NULL DEFAULT '未披露' COMMENT '扣非净利润增速',
  `weighted_roe` varchar(128) NOT NULL DEFAULT '未披露' COMMENT '加权ROE',
  `debt_asset_ratio` varchar(128) NOT NULL DEFAULT '未披露' COMMENT '资产负债率',
  `operating_cash_flow` varchar(128) NOT NULL DEFAULT '未披露' COMMENT '经营现金流净额',
  `inventory_receivable_turnover_days` varchar(255) NOT NULL DEFAULT '未披露' COMMENT '存货及应收周转天数',
  `core_risk_tags` varchar(1000) NOT NULL DEFAULT '未披露' COMMENT '核心风险标签',
  `due_diligence_rating` varchar(128) NOT NULL DEFAULT '未评级' COMMENT '尽调综合评级',
  `report_content` longtext NOT NULL COMMENT '完整Markdown分析报告',
  `metadata_json` longtext NULL COMMENT '报告元数据JSON',
  `create_dept` bigint NULL COMMENT '创建部门',
  `create_by` bigint NULL COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by` bigint NULL COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag` char(1) NOT NULL DEFAULT '0' COMMENT '删除标志',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_financial_report_tenant_report` (`tenant_id`, `report_id`),
  KEY `idx_financial_report_company_period` (`tenant_id`, `company_name`, `report_period`),
  KEY `idx_financial_report_created` (`tenant_id`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='产业基金企业财报分析结果';

-- 左侧一级目录：业务管理；子菜单：财报分析结果。
INSERT IGNORE INTO `sys_menu` VALUES
(19100, '业务管理', 0, 5, 'business', '', '', 1, 0, 'M', '0', '0', '', 'tabler:briefcase', 103, 1, NOW(), NULL, NULL, '业务结果管理目录'),
(19101, '财报分析结果', 19100, 1, 'financial-report', 'business/financial-report/index', '', 1, 0, 'C', '0', '0', 'business:financial-report:list', 'tabler:report-analytics', 103, 1, NOW(), NULL, NULL, '企业财报分析结果管理'),
(19102, '财报结果查询', 19101, 1, '#', '', '', 1, 0, 'F', '0', '0', 'business:financial-report:query', '#', 103, 1, NOW(), NULL, NULL, ''),
(19103, '财报结果删除', 19101, 2, '#', '', '', 1, 0, 'F', '0', '0', 'business:financial-report:remove', '#', 103, 1, NOW(), NULL, NULL, ''),
(19104, '财报报告下载', 19101, 3, '#', '', '', 1, 0, 'F', '0', '0', 'business:financial-report:download', '#', 103, 1, NOW(), NULL, NULL, '');

-- 已存在菜单时同步路径、名称和权限，避免 INSERT IGNORE 留下旧配置。
UPDATE `sys_menu`
SET `menu_name` = '业务管理', `parent_id` = 0, `order_num` = 5,
    `path` = 'business', `component` = '', `menu_type` = 'M',
    `visible` = '0', `status` = '0', `icon` = 'tabler:briefcase',
    `remark` = '业务结果管理目录', `update_time` = NOW()
WHERE `menu_id` = 19100;

UPDATE `sys_menu`
SET `menu_name` = '财报分析结果', `parent_id` = 19100, `order_num` = 1,
    `path` = 'financial-report', `component` = 'business/financial-report/index',
    `menu_type` = 'C', `visible` = '0', `status` = '0',
    `perms` = 'business:financial-report:list', `icon` = 'tabler:report-analytics',
    `remark` = '企业财报分析结果管理',
    `update_time` = NOW()
WHERE `menu_id` = 19101;

UPDATE `sys_menu`
SET `menu_name` = '财报结果查询', `parent_id` = 19101, `order_num` = 1,
    `path` = '#', `component` = '', `menu_type` = 'F', `visible` = '0', `status` = '0',
    `perms` = 'business:financial-report:query', `icon` = '#', `update_time` = NOW()
WHERE `menu_id` = 19102;

UPDATE `sys_menu`
SET `menu_name` = '财报结果删除', `parent_id` = 19101, `order_num` = 2,
    `path` = '#', `component` = '', `menu_type` = 'F', `visible` = '0', `status` = '0',
    `perms` = 'business:financial-report:remove', `icon` = '#', `update_time` = NOW()
WHERE `menu_id` = 19103;

UPDATE `sys_menu`
SET `menu_name` = '财报报告下载', `parent_id` = 19101, `order_num` = 3,
    `path` = '#', `component` = '', `menu_type` = 'F', `visible` = '0', `status` = '0',
    `perms` = 'business:financial-report:download', `icon` = '#', `update_time` = NOW()
WHERE `menu_id` = 19104;

-- 默认给现有“管理员”角色授权；超级管理员无需写角色菜单关联。
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT `role_id`, 19100 FROM `sys_role` WHERE `role_key` = 'admin' AND `del_flag` = '0';
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT `role_id`, 19101 FROM `sys_role` WHERE `role_key` = 'admin' AND `del_flag` = '0';
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT `role_id`, 19102 FROM `sys_role` WHERE `role_key` = 'admin' AND `del_flag` = '0';
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT `role_id`, 19103 FROM `sys_role` WHERE `role_key` = 'admin' AND `del_flag` = '0';
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT `role_id`, 19104 FROM `sys_role` WHERE `role_key` = 'admin' AND `del_flag` = '0';

-- ---------------------------------------------------------------------------
-- Skill管理——财报分析Skill管理
-- 财报 Skill 本体由 Python 智能体以 SKILL.md + dimension.json 文件持久化；
-- 此处只配置后台菜单和增删改查权限。
-- ---------------------------------------------------------------------------

INSERT IGNORE INTO `sys_menu` VALUES
(19200, 'Skill管理', 0, 3, 'skill-management', '', '', 1, 0, 'M', '0', '0', '', 'tabler:settings-code', 103, 1, NOW(), NULL, NULL, '智能体Skill管理目录'),
(19201, '财报分析Skill管理', 19200, 1, 'financial-report', 'skill/financial-report/index', '', 1, 0, 'C', '0', '0', 'skill:financial-report:list', 'tabler:file-analytics', 103, 1, NOW(), NULL, NULL, '财报分析智能体独立Skill管理'),
(19202, '财报Skill查询', 19201, 1, '#', '', '', 1, 0, 'F', '0', '0', 'skill:financial-report:query', '#', 103, 1, NOW(), NULL, NULL, ''),
(19203, '财报Skill新增', 19201, 2, '#', '', '', 1, 0, 'F', '0', '0', 'skill:financial-report:add', '#', 103, 1, NOW(), NULL, NULL, ''),
(19204, '财报Skill修改', 19201, 3, '#', '', '', 1, 0, 'F', '0', '0', 'skill:financial-report:edit', '#', 103, 1, NOW(), NULL, NULL, ''),
(19205, '财报Skill删除', 19201, 4, '#', '', '', 1, 0, 'F', '0', '0', 'skill:financial-report:remove', '#', 103, 1, NOW(), NULL, NULL, '');

-- 已存在菜单时同步配置，保证 SQL 可重复执行。
UPDATE `sys_menu`
SET `menu_name` = 'Skill管理', `parent_id` = 0, `order_num` = 3,
    `path` = 'skill-management', `component` = '', `menu_type` = 'M',
    `visible` = '0', `status` = '0', `perms` = '',
    `icon` = 'tabler:settings-code', `remark` = '智能体Skill管理目录',
    `update_time` = NOW()
WHERE `menu_id` = 19200;

UPDATE `sys_menu`
SET `menu_name` = '财报分析Skill管理', `parent_id` = 19200, `order_num` = 1,
    `path` = 'financial-report', `component` = 'skill/financial-report/index',
    `menu_type` = 'C', `visible` = '0', `status` = '0',
    `perms` = 'skill:financial-report:list', `icon` = 'tabler:file-analytics',
    `remark` = '财报分析智能体独立Skill管理',
    `update_time` = NOW()
WHERE `menu_id` = 19201;

UPDATE `sys_menu`
SET `menu_name` = '财报Skill查询', `parent_id` = 19201, `order_num` = 1,
    `path` = '#', `component` = '', `menu_type` = 'F', `visible` = '0', `status` = '0',
    `perms` = 'skill:financial-report:query', `icon` = '#', `update_time` = NOW()
WHERE `menu_id` = 19202;

UPDATE `sys_menu`
SET `menu_name` = '财报Skill新增', `parent_id` = 19201, `order_num` = 2,
    `path` = '#', `component` = '', `menu_type` = 'F', `visible` = '0', `status` = '0',
    `perms` = 'skill:financial-report:add', `icon` = '#', `update_time` = NOW()
WHERE `menu_id` = 19203;

UPDATE `sys_menu`
SET `menu_name` = '财报Skill修改', `parent_id` = 19201, `order_num` = 3,
    `path` = '#', `component` = '', `menu_type` = 'F', `visible` = '0', `status` = '0',
    `perms` = 'skill:financial-report:edit', `icon` = '#', `update_time` = NOW()
WHERE `menu_id` = 19204;

UPDATE `sys_menu`
SET `menu_name` = '财报Skill删除', `parent_id` = 19201, `order_num` = 4,
    `path` = '#', `component` = '', `menu_type` = 'F', `visible` = '0', `status` = '0',
    `perms` = 'skill:financial-report:remove', `icon` = '#', `update_time` = NOW()
WHERE `menu_id` = 19205;

-- 给管理员角色授权。
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT `role_id`, `menu_id`
FROM `sys_role`
CROSS JOIN (
  SELECT 19200 AS `menu_id` UNION ALL SELECT 19201 UNION ALL SELECT 19202
  UNION ALL SELECT 19203 UNION ALL SELECT 19204 UNION ALL SELECT 19205
) `skill_menu`
WHERE `role_key` = 'admin' AND `del_flag` = '0';

-- 同时显式给当前用户（默认 admin，user_id=1）已关联的全部角色授权。
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT `user_role`.`role_id`, `skill_menu`.`menu_id`
FROM `sys_user_role` `user_role`
CROSS JOIN (
  SELECT 19200 AS `menu_id` UNION ALL SELECT 19201 UNION ALL SELECT 19202
  UNION ALL SELECT 19203 UNION ALL SELECT 19204 UNION ALL SELECT 19205
) `skill_menu`
WHERE `user_role`.`user_id` = 1;

-- ---------------------------------------------------------------------------
-- Prompt管理——财报分析Prompt管理
-- 财报 Prompt 本体由 Python 智能体以 Markdown + index.json 文件持久化；
-- 此处只配置后台菜单、上传 Prompt 文件入口和查询、修改权限。
-- ---------------------------------------------------------------------------

INSERT IGNORE INTO `sys_menu` VALUES
(19300, 'Prompt管理', 0, 2, 'prompt-management', '', '', 1, 0, 'M', '0', '0', '', 'tabler:prompt', 103, 1, NOW(), NULL, NULL, '智能体Prompt管理目录'),
(19301, '财报分析Prompt管理', 19300, 1, 'financial-report', 'prompt/financial-report/index', '', 1, 0, 'C', '0', '0', 'prompt:financial-report:list', 'tabler:file-text-ai', 103, 1, NOW(), NULL, NULL, '财报分析智能体系统Prompt管理'),
(19302, '财报Prompt查询', 19301, 1, '#', '', '', 1, 0, 'F', '0', '0', 'prompt:financial-report:query', '#', 103, 1, NOW(), NULL, NULL, ''),
(19304, '财报Prompt修改', 19301, 2, '#', '', '', 1, 0, 'F', '0', '0', 'prompt:financial-report:edit', '#', 103, 1, NOW(), NULL, NULL, '');

-- 已存在菜单时同步中文名称、组件路径和权限，保证 SQL 可重复执行。
UPDATE `sys_menu`
SET `menu_name` = 'Prompt管理', `parent_id` = 0, `order_num` = 2,
    `path` = 'prompt-management', `component` = '', `menu_type` = 'M',
    `visible` = '0', `status` = '0', `perms` = '',
    `icon` = 'tabler:prompt', `remark` = '智能体Prompt管理目录',
    `update_time` = NOW()
WHERE `menu_id` = 19300;

UPDATE `sys_menu`
SET `menu_name` = '财报分析Prompt管理', `parent_id` = 19300, `order_num` = 1,
    `path` = 'financial-report', `component` = 'prompt/financial-report/index',
    `menu_type` = 'C', `visible` = '0', `status` = '0',
    `perms` = 'prompt:financial-report:list', `icon` = 'tabler:file-text-ai',
    `remark` = '财报分析智能体系统Prompt管理',
    `update_time` = NOW()
WHERE `menu_id` = 19301;

UPDATE `sys_menu`
SET `menu_name` = '财报Prompt查询', `parent_id` = 19301, `order_num` = 1,
    `path` = '#', `component` = '', `menu_type` = 'F', `visible` = '0', `status` = '0',
    `perms` = 'prompt:financial-report:query', `icon` = '#', `update_time` = NOW()
WHERE `menu_id` = 19302;

UPDATE `sys_menu`
SET `menu_name` = '财报Prompt修改', `parent_id` = 19301, `order_num` = 2,
    `path` = '#', `component` = '', `menu_type` = 'F', `visible` = '0', `status` = '0',
    `perms` = 'prompt:financial-report:edit', `icon` = '#', `update_time` = NOW()
WHERE `menu_id` = 19304;

-- 清理旧版本已配置的新增、删除权限。
DELETE FROM `sys_role_menu` WHERE `menu_id` IN (19303, 19305);
DELETE FROM `sys_menu` WHERE `menu_id` IN (19303, 19305);

-- 给管理员角色授权。
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT `role_id`, `menu_id`
FROM `sys_role`
CROSS JOIN (
  SELECT 19300 AS `menu_id` UNION ALL SELECT 19301 UNION ALL SELECT 19302
  UNION ALL SELECT 19304
) `prompt_menu`
WHERE `role_key` = 'admin' AND `del_flag` = '0';

-- 同时显式给当前用户（默认 admin，user_id=1）已关联的全部角色授权。
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT `user_role`.`role_id`, `prompt_menu`.`menu_id`
FROM `sys_user_role` `user_role`
CROSS JOIN (
  SELECT 19300 AS `menu_id` UNION ALL SELECT 19301 UNION ALL SELECT 19302
  UNION ALL SELECT 19304
) `prompt_menu`
WHERE `user_role`.`user_id` = 1;

-- ---------------------------------------------------------------------------
-- 一级菜单统一排序
-- 对话管理、智能体管理保持原位置；随后依次为 Prompt、Skill、MCP、业务。
-- 其余一级菜单只整体后移，原有相对顺序保持不变。
-- ---------------------------------------------------------------------------
UPDATE `sys_menu` SET `order_num` = 2, `update_time` = NOW() WHERE `menu_id` = 19300 AND `parent_id` = 0;
UPDATE `sys_menu` SET `order_num` = 3, `update_time` = NOW() WHERE `menu_id` = 19200 AND `parent_id` = 0;
UPDATE `sys_menu` SET `order_num` = 4, `update_time` = NOW() WHERE `menu_id` = 2000 AND `parent_id` = 0;
UPDATE `sys_menu` SET `order_num` = 5, `update_time` = NOW() WHERE `menu_id` = 19100 AND `parent_id` = 0;

UPDATE `sys_menu` SET `order_num` = 6, `update_time` = NOW() WHERE `menu_id` IN (1, 2) AND `parent_id` = 0;
UPDATE `sys_menu` SET `order_num` = 7, `update_time` = NOW() WHERE `menu_id` = 3 AND `parent_id` = 0;
UPDATE `sys_menu` SET `order_num` = 8, `update_time` = NOW() WHERE `menu_id` = 11616 AND `parent_id` = 0;
UPDATE `sys_menu` SET `order_num` = 9, `update_time` = NOW() WHERE `menu_id` = 11618 AND `parent_id` = 0;
UPDATE `sys_menu` SET `order_num` = 10, `update_time` = NOW() WHERE `menu_id` = 6 AND `parent_id` = 0;
