-- 智能填单：标准 MCP 码值、Mock 故障规则、领域 Skill 与运行指标。
-- 可重复执行；保留 industry_fund_option 现有数据。

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `industry_fund_mcp_mock_rule` (
  `id` bigint NOT NULL,
  `tenant_id` varchar(20) NOT NULL DEFAULT '000000',
  `field_code` varchar(128) NOT NULL,
  `response_mode` varchar(16) NOT NULL DEFAULT 'NORMAL' COMMENT 'NORMAL/EMPTY/ERROR',
  `delay_ms` int NOT NULL DEFAULT 0,
  `error_code` varchar(64) NULL,
  `error_message` varchar(500) NULL,
  `status` char(1) NOT NULL DEFAULT '0',
  `create_dept` bigint NULL,
  `create_by` bigint NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by` bigint NULL,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_industry_mcp_rule_field` (`tenant_id`, `field_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能填单MCP Mock故障规则';

CREATE TABLE IF NOT EXISTS `industry_fund_skill` (
  `id` bigint NOT NULL,
  `tenant_id` varchar(20) NOT NULL DEFAULT '000000',
  `skill_code` varchar(128) NOT NULL,
  `title` varchar(200) NOT NULL,
  `section_key` varchar(64) NOT NULL,
  `field_codes_json` text NOT NULL,
  `field_contracts_json` longtext NULL COMMENT '完整字段契约JSON',
  `tools_json` longtext NULL COMMENT 'Skill工具与MCP绑定JSON',
  `instructions` longtext NOT NULL,
  `sort_order` int NOT NULL DEFAULT 0,
  `status` char(1) NOT NULL DEFAULT '0',
  `version_no` int NOT NULL DEFAULT 1,
  `create_dept` bigint NULL,
  `create_by` bigint NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by` bigint NULL,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_industry_skill_code` (`tenant_id`, `skill_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能填单领域Skill';

CREATE TABLE IF NOT EXISTS `industry_fund_skill_version` (
  `id` bigint NOT NULL,
  `tenant_id` varchar(20) NOT NULL DEFAULT '000000',
  `skill_id` bigint NOT NULL,
  `version_no` int NOT NULL,
  `snapshot_json` longtext NOT NULL,
  `change_note` varchar(500) NULL,
  `create_dept` bigint NULL,
  `create_by` bigint NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by` bigint NULL,
  `update_time` datetime NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_industry_skill_version` (`tenant_id`, `skill_id`, `version_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能填单Skill版本';

SET @schema_name = DATABASE();
SET @sql = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=@schema_name AND table_name='industry_fund_recognition_task' AND column_name='mcp_duration_ms'),
  'SELECT 1', 'ALTER TABLE `industry_fund_recognition_task` ADD COLUMN `mcp_duration_ms` bigint NULL COMMENT ''MCP耗时(ms)'' AFTER `retry_count`');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=@schema_name AND table_name='industry_fund_recognition_task' AND column_name='mcp_call_count'),
  'SELECT 1', 'ALTER TABLE `industry_fund_recognition_task` ADD COLUMN `mcp_call_count` int NULL COMMENT ''MCP调用次数'' AFTER `mcp_duration_ms`');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=@schema_name AND table_name='industry_fund_recognition_task' AND column_name='mcp_fallback_count'),
  'SELECT 1', 'ALTER TABLE `industry_fund_recognition_task` ADD COLUMN `mcp_fallback_count` int NULL COMMENT ''MCP缓存降级次数'' AFTER `mcp_call_count`');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=@schema_name AND table_name='industry_fund_recognition_task' AND column_name='skill_snapshot_json'),
  'SELECT 1', 'ALTER TABLE `industry_fund_recognition_task` ADD COLUMN `skill_snapshot_json` longtext NULL COMMENT ''识别Skill版本快照'' AFTER `mcp_fallback_count`');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

INSERT INTO `industry_fund_skill`
(`id`,`tenant_id`,`skill_code`,`title`,`section_key`,`field_codes_json`,`instructions`,`sort_order`,`status`,`version_no`,`create_dept`,`create_by`,`create_time`)
SELECT 19401,'000000','industry-fund-basic-info','基本信息抽取','basicInfo',
'["companyId","fundId","investmentRound","projectName","projectState","enterpriseStage","projectActive","creditCode","isOverseaInvest","isInvestProject","projectSource","industryType","sourceOfSubjectMatter","projectLeader","memberList","departmentId","riskControlId","socialInvestmentAmt","regionCode","businessSummary","companyAbbreviation","investmentHighlights","projectRemark"]',
'负责 basicInfo 页签全部字段。逐字段遵守完整字段契约，仅使用当前填单材料中的可定位证据；证据不足的字段不输出。除投资亮点允许在证据支持下归纳并标记为 POLISHED 外，其他字段只做原文抽取，不得补造、推断或跨字段替代。下拉及多选字段先提取业务名称，再调用本 Skill 声明的 option-dictionary 工具通过 MCP 查询和匹配系统码值，禁止猜测或直接生成 ID。industryType、departmentId、regionCode 是 tree-select：按 parentValue 展示父子树并保存最终节点 value；其他下拉仍使用普通平铺选择。页面展示 label 中文名称，草稿保存和 JSON 导出只使用 value 码值。',10,'0',1,103,1,NOW()
WHERE NOT EXISTS (SELECT 1 FROM `industry_fund_skill` WHERE `tenant_id`='000000' AND `skill_code`='industry-fund-basic-info');

INSERT INTO `industry_fund_skill`
(`id`,`tenant_id`,`skill_code`,`title`,`section_key`,`field_codes_json`,`instructions`,`sort_order`,`status`,`version_no`,`create_dept`,`create_by`,`create_time`)
SELECT 19402,'000000','industry-fund-investment','投资情况抽取','investment',
'["agreementDate","agreementAmount","preInvestmentValuation","postInvestmentValuation","latestInvestmentValuation","ccy","firstInvestmentDate","totalInvestment","totalRecovered","exitAmount","remainAmount","fairValue","latestRatio","contributionRemark"]',
'负责 investment 页签全部字段。逐字段遵守完整字段契约，仅使用当前填单材料中的可定位证据；证据不足的字段不输出。严格区分协议金额、累计投资、累计回收、退出本金、剩余本金、估值和公允价值等业务口径，不得跨字段替代、自行计算或反推。金额仅做元、万元等数量级换算并保留原币种口径，比例返回不带百分号的数值，日期按字段契约输出。币种等下拉字段必须调用本 Skill 声明的 option-dictionary 工具通过 MCP 查询和匹配系统码值；对应字段使用普通平铺下拉，页面展示 label 中文名称，草稿保存和 JSON 导出只使用 value 码值。',20,'0',1,103,1,NOW()
WHERE NOT EXISTS (SELECT 1 FROM `industry_fund_skill` WHERE `tenant_id`='000000' AND `skill_code`='industry-fund-investment');

INSERT INTO `industry_fund_skill`
(`id`,`tenant_id`,`skill_code`,`title`,`section_key`,`field_codes_json`,`instructions`,`sort_order`,`status`,`version_no`,`create_dept`,`create_by`,`create_time`)
SELECT 19403,'000000','industry-fund-enterprise-selection','企业评选抽取','selection',
'["isStartupTech","isSpecializedRefined","isUnicorn","isPotentialUnicorn","isTalentPlan","isHighNewTech","isBelongMinorEnterprise","isGazelle","isAlevelTaxpayer","isEnjoyNationalFinancial","otherDesc"]',
'负责 selection 页签全部字段。逐字段遵守完整字段契约，仅使用当前填单材料中的证书、政府名单、认定文件或正式结论。明确肯定时返回 true，明确否定时返回 false；没有相关证据时不输出，不得把缺少证据当作 false。禁止根据企业名称、行业、规模、估值、专利或成长性推断资质。未被结构化字段覆盖的其他明确资质写入其他说明，并附可定位证据。',30,'0',1,103,1,NOW()
WHERE NOT EXISTS (SELECT 1 FROM `industry_fund_skill` WHERE `tenant_id`='000000' AND `skill_code`='industry-fund-enterprise-selection');

INSERT INTO `industry_fund_skill_version`
(`id`,`tenant_id`,`skill_id`,`version_no`,`snapshot_json`,`change_note`,`create_dept`,`create_by`,`create_time`)
SELECT 19404,'000000',s.id,1,JSON_OBJECT('id',s.id,'skillCode',s.skill_code,'title',s.title,
  'sectionKey',s.section_key,'fieldCodes',CAST(s.field_codes_json AS JSON),
  'fieldContracts',CAST(s.field_contracts_json AS JSON),'tools',CAST(s.tools_json AS JSON),'instructions',s.instructions,
  'sortOrder',s.sort_order,'status',s.status,'versionNo',s.version_no),'初始化版本',103,1,NOW()
FROM `industry_fund_skill` s WHERE s.tenant_id='000000' AND s.skill_code='industry-fund-basic-info'
AND NOT EXISTS (SELECT 1 FROM `industry_fund_skill_version` v WHERE v.tenant_id='000000' AND v.skill_id=s.id AND v.version_no=1);
INSERT INTO `industry_fund_skill_version`
(`id`,`tenant_id`,`skill_id`,`version_no`,`snapshot_json`,`change_note`,`create_dept`,`create_by`,`create_time`)
SELECT 19405,'000000',s.id,1,JSON_OBJECT('id',s.id,'skillCode',s.skill_code,'title',s.title,
  'sectionKey',s.section_key,'fieldCodes',CAST(s.field_codes_json AS JSON),
  'fieldContracts',CAST(s.field_contracts_json AS JSON),'tools',CAST(s.tools_json AS JSON),'instructions',s.instructions,
  'sortOrder',s.sort_order,'status',s.status,'versionNo',s.version_no),'初始化版本',103,1,NOW()
FROM `industry_fund_skill` s WHERE s.tenant_id='000000' AND s.skill_code='industry-fund-investment'
AND NOT EXISTS (SELECT 1 FROM `industry_fund_skill_version` v WHERE v.tenant_id='000000' AND v.skill_id=s.id AND v.version_no=1);
INSERT INTO `industry_fund_skill_version`
(`id`,`tenant_id`,`skill_id`,`version_no`,`snapshot_json`,`change_note`,`create_dept`,`create_by`,`create_time`)
SELECT 19406,'000000',s.id,1,JSON_OBJECT('id',s.id,'skillCode',s.skill_code,'title',s.title,
  'sectionKey',s.section_key,'fieldCodes',CAST(s.field_codes_json AS JSON),
  'fieldContracts',CAST(s.field_contracts_json AS JSON),'tools',CAST(s.tools_json AS JSON),'instructions',s.instructions,
  'sortOrder',s.sort_order,'status',s.status,'versionNo',s.version_no),'初始化版本',103,1,NOW()
FROM `industry_fund_skill` s WHERE s.tenant_id='000000' AND s.skill_code='industry-fund-enterprise-selection'
AND NOT EXISTS (SELECT 1 FROM `industry_fund_skill_version` v WHERE v.tenant_id='000000' AND v.skill_id=s.id AND v.version_no=1);

INSERT INTO `sys_config`
(`config_id`,`tenant_id`,`config_name`,`config_key`,`config_value`,`config_type`,`create_dept`,`create_by`,`create_time`,`remark`)
SELECT 19410,'000000','智能填单-码值MCP地址','industry.fund.optionMcpUrl','http://127.0.0.1:6039/mcp/industry-fund-options','N',103,1,NOW(),'标准Streamable HTTP MCP地址'
WHERE NOT EXISTS (SELECT 1 FROM `sys_config` WHERE `tenant_id`='000000' AND `config_key`='industry.fund.optionMcpUrl');
INSERT INTO `sys_config` (`config_id`,`tenant_id`,`config_name`,`config_key`,`config_value`,`config_type`,`create_dept`,`create_by`,`create_time`,`remark`)
SELECT 19411,'000000','智能填单-MCP调用超时秒数','industry.fund.optionMcpTimeoutSeconds','8','N',103,1,NOW(),'码值MCP调用超时'
WHERE NOT EXISTS (SELECT 1 FROM `sys_config` WHERE `tenant_id`='000000' AND `config_key`='industry.fund.optionMcpTimeoutSeconds');
INSERT INTO `sys_config` (`config_id`,`tenant_id`,`config_name`,`config_key`,`config_value`,`config_type`,`create_dept`,`create_by`,`create_time`,`remark`)
SELECT 19412,'000000','智能填单-MCP新鲜缓存分钟','industry.fund.optionMcpFreshMinutes','5','N',103,1,NOW(),'正常返回缓存时长'
WHERE NOT EXISTS (SELECT 1 FROM `sys_config` WHERE `tenant_id`='000000' AND `config_key`='industry.fund.optionMcpFreshMinutes');
INSERT INTO `sys_config` (`config_id`,`tenant_id`,`config_name`,`config_key`,`config_value`,`config_type`,`create_dept`,`create_by`,`create_time`,`remark`)
SELECT 19413,'000000','智能填单-MCP旧缓存小时','industry.fund.optionMcpStaleHours','24','N',103,1,NOW(),'MCP故障时最近成功结果有效期'
WHERE NOT EXISTS (SELECT 1 FROM `sys_config` WHERE `tenant_id`='000000' AND `config_key`='industry.fund.optionMcpStaleHours');
INSERT INTO `sys_config` (`config_id`,`tenant_id`,`config_name`,`config_key`,`config_value`,`config_type`,`create_dept`,`create_by`,`create_time`,`remark`)
SELECT 19414,'000000','智能填单-MCP Mock故障模拟','industry.fund.optionMcpFaultEnabled','false','N',103,1,NOW(),'默认关闭，开启后Mock规则中的延迟和错误生效'
WHERE NOT EXISTS (SELECT 1 FROM `sys_config` WHERE `tenant_id`='000000' AND `config_key`='industry.fund.optionMcpFaultEnabled');

UPDATE `sys_menu` SET `menu_name`='MCP Mock管理', `path`='mcp-mock',
  `component`='industry-fund/mcp-mock/index', `perms`='industry:fund:mock:list',
  `icon`='tabler:api-app', `remark`='智能填单码值MCP Mock数据与故障规则管理', `update_time`=NOW()
WHERE `menu_id`=19009;

INSERT IGNORE INTO `sys_menu` VALUES
(19420,'智能填单Skill管理',19200,2,'industry-fund','skill/industry-fund/index','',1,0,'C','0','0','skill:industry-fund:list','tabler:forms',103,1,NOW(),NULL,NULL,'智能填单领域Skill管理'),
(19421,'智能填单Skill查询',19420,1,'#','','',1,0,'F','0','0','skill:industry-fund:query','#',103,1,NOW(),NULL,NULL,''),
(19422,'智能填单Skill修改',19420,2,'#','','',1,0,'F','0','0','skill:industry-fund:edit','#',103,1,NOW(),NULL,NULL,''),
(19423,'智能填单Skill启停',19420,3,'#','','',1,0,'F','0','0','skill:industry-fund:enable','#',103,1,NOW(),NULL,NULL,''),
(19424,'智能填单Skill版本回退',19420,4,'#','','',1,0,'F','0','0','skill:industry-fund:rollback','#',103,1,NOW(),NULL,NULL,''),
(19430,'MCP Mock查询',19009,1,'#','','',1,0,'F','0','0','industry:fund:mock:query','#',103,1,NOW(),NULL,NULL,''),
(19431,'MCP Mock新增',19009,2,'#','','',1,0,'F','0','0','industry:fund:mock:add','#',103,1,NOW(),NULL,NULL,''),
(19432,'MCP Mock修改',19009,3,'#','','',1,0,'F','0','0','industry:fund:mock:edit','#',103,1,NOW(),NULL,NULL,''),
(19433,'MCP Mock删除',19009,4,'#','','',1,0,'F','0','0','industry:fund:mock:remove','#',103,1,NOW(),NULL,NULL,''),
(19434,'MCP Mock测试',19009,5,'#','','',1,0,'F','0','0','industry:fund:mock:test','#',103,1,NOW(),NULL,NULL,''),
(19435,'MCP Mock故障配置',19009,6,'#','','',1,0,'F','0','0','industry:fund:mock:fault','#',103,1,NOW(),NULL,NULL,'');

-- 重复执行时同时修复曾被 latin1 客户端二次编码的中文种子数据。
UPDATE `industry_fund_skill` SET
  `title`='基本信息抽取',
  `instructions`='负责 basicInfo 页签全部字段。逐字段遵守完整字段契约，仅使用当前填单材料中的可定位证据；证据不足的字段不输出。除投资亮点允许在证据支持下归纳并标记为 POLISHED 外，其他字段只做原文抽取，不得补造、推断或跨字段替代。下拉及多选字段先提取业务名称，再调用本 Skill 声明的工具通过 MCP 查询和匹配系统码值，禁止猜测或直接生成 ID。'
WHERE `tenant_id`='000000' AND `skill_code`='industry-fund-basic-info';
UPDATE `industry_fund_skill` SET
  `title`='投资情况抽取',
  `instructions`='负责 investment 页签全部字段。逐字段遵守完整字段契约，仅使用当前填单材料中的可定位证据；证据不足的字段不输出。严格区分协议金额、累计投资、累计回收、退出本金、剩余本金、估值和公允价值等业务口径，不得跨字段替代、自行计算或反推。金额仅做元、万元等数量级换算并保留原币种口径，比例返回不带百分号的数值，日期按字段契约输出。币种等下拉字段必须调用本 Skill 声明的工具通过 MCP 查询和匹配系统码值。'
WHERE `tenant_id`='000000' AND `skill_code`='industry-fund-investment';
UPDATE `industry_fund_skill` SET
  `title`='企业评选抽取',
  `instructions`='负责 selection 页签全部字段。逐字段遵守完整字段契约，仅使用当前填单材料中的证书、政府名单、认定文件或正式结论。明确肯定时返回 true，明确否定时返回 false；没有相关证据时不输出，不得把缺少证据当作 false。禁止根据企业名称、行业、规模、估值、专利或成长性推断资质。未被结构化字段覆盖的其他明确资质写入其他说明，并附可定位证据。'
WHERE `tenant_id`='000000' AND `skill_code`='industry-fund-enterprise-selection';

UPDATE `industry_fund_skill_version` v
JOIN `industry_fund_skill` s ON s.`id`=v.`skill_id` AND s.`tenant_id`=v.`tenant_id`
SET v.`snapshot_json`=JSON_OBJECT('id',s.id,'skillCode',s.skill_code,'title',s.title,
  'sectionKey',s.section_key,'fieldCodes',CAST(s.field_codes_json AS JSON),
  'fieldContracts',CAST(s.field_contracts_json AS JSON),'tools',CAST(s.tools_json AS JSON),'instructions',s.instructions,
  'sortOrder',s.sort_order,'status',s.status,'versionNo',s.version_no),
  v.`change_note`='初始化版本'
WHERE v.`tenant_id`='000000' AND v.`version_no`=1
  AND s.`skill_code` IN ('industry-fund-basic-info','industry-fund-investment','industry-fund-enterprise-selection');

UPDATE `sys_config` SET `config_name`=CASE `config_key`
  WHEN 'industry.fund.optionMcpUrl' THEN '智能填单-码值MCP地址'
  WHEN 'industry.fund.optionMcpTimeoutSeconds' THEN '智能填单-MCP调用超时秒数'
  WHEN 'industry.fund.optionMcpFreshMinutes' THEN '智能填单-MCP新鲜缓存分钟'
  WHEN 'industry.fund.optionMcpStaleHours' THEN '智能填单-MCP旧缓存小时'
  WHEN 'industry.fund.optionMcpFaultEnabled' THEN '智能填单-MCP Mock故障模拟' END,
  `remark`=CASE `config_key`
  WHEN 'industry.fund.optionMcpUrl' THEN '标准Streamable HTTP MCP地址'
  WHEN 'industry.fund.optionMcpTimeoutSeconds' THEN '码值MCP调用超时'
  WHEN 'industry.fund.optionMcpFreshMinutes' THEN '正常返回缓存时长'
  WHEN 'industry.fund.optionMcpStaleHours' THEN 'MCP故障时最近成功结果有效期'
  WHEN 'industry.fund.optionMcpFaultEnabled' THEN '默认关闭，开启后Mock规则中的延迟和错误生效' END
WHERE `tenant_id`='000000' AND `config_key` IN (
  'industry.fund.optionMcpUrl','industry.fund.optionMcpTimeoutSeconds',
  'industry.fund.optionMcpFreshMinutes','industry.fund.optionMcpStaleHours',
  'industry.fund.optionMcpFaultEnabled');

UPDATE `sys_menu` SET `menu_name`=CASE `menu_id`
  WHEN 19009 THEN 'MCP Mock管理'
  WHEN 19420 THEN '智能填单Skill管理'
  WHEN 19421 THEN '智能填单Skill查询'
  WHEN 19422 THEN '智能填单Skill修改'
  WHEN 19423 THEN '智能填单Skill启停'
  WHEN 19424 THEN '智能填单Skill版本回退'
  WHEN 19430 THEN 'MCP Mock查询'
  WHEN 19431 THEN 'MCP Mock新增'
  WHEN 19432 THEN 'MCP Mock修改'
  WHEN 19433 THEN 'MCP Mock删除'
  WHEN 19434 THEN 'MCP Mock测试'
  WHEN 19435 THEN 'MCP Mock故障配置' END,
  `remark`=CASE WHEN `menu_id`=19009 THEN '智能填单码值MCP Mock数据与故障规则管理'
    WHEN `menu_id`=19420 THEN '智能填单领域Skill管理' ELSE `remark` END,
  `update_time`=NOW()
WHERE `menu_id` IN (19009,19420,19421,19422,19423,19424,19430,19431,19432,19433,19434,19435);
