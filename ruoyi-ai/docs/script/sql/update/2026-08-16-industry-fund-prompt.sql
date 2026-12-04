-- 智能填单最终模型 Prompt：模板、发布版本和后台菜单。
-- 可重复执行；运行时只使用已发布版本，不在 Java 中保留提示词兜底。

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `ai_prompt` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Prompt ID',
  `tenant_id` varchar(20) NOT NULL DEFAULT '000000' COMMENT '租户编号',
  `prompt_key` varchar(100) NOT NULL COMMENT 'Prompt 唯一标识',
  `display_name` varchar(100) NOT NULL COMMENT '显示名称',
  `category` varchar(50) NOT NULL DEFAULT 'GENERAL' COMMENT 'Prompt 分类',
  `description` text NULL COMMENT 'Prompt 描述',
  `status` varchar(32) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PUBLISHED/DISABLED',
  `active_version` int NULL COMMENT '当前发布版本',
  `latest_version` int NOT NULL DEFAULT 1 COMMENT '最新版本（含草稿）',
  `create_dept` bigint NULL,
  `create_by` bigint NULL,
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_by` bigint NULL,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ai_prompt_key` (`prompt_key`),
  KEY `idx_ai_prompt_status_category` (`status`,`category`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Prompt 配置中心';

CREATE TABLE IF NOT EXISTS `ai_prompt_version` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'Prompt 版本 ID',
  `tenant_id` varchar(20) NOT NULL DEFAULT '000000' COMMENT '租户编号',
  `prompt_id` bigint NOT NULL COMMENT 'Prompt ID',
  `version` int NOT NULL COMMENT '版本号',
  `content` mediumtext NOT NULL COMMENT 'Prompt 模板内容',
  `variables_json` text NULL COMMENT '模板变量 JSON',
  `change_log` varchar(500) NULL COMMENT '版本变更说明',
  `status` varchar(32) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PUBLISHED/ARCHIVED',
  `checksum` varchar(64) NOT NULL COMMENT '内容 SHA-256',
  `publish_time` datetime NULL COMMENT '发布时间',
  `create_dept` bigint NULL,
  `create_by` bigint NULL,
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_by` bigint NULL,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ai_prompt_version` (`prompt_id`,`version`),
  KEY `idx_ai_prompt_version_status` (`prompt_id`,`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Prompt 版本历史';

-- 兼容已执行旧版脚本的数据库。MySQL 不支持 ADD COLUMN IF NOT EXISTS，
-- 因此通过 information_schema 生成可重复执行的 ALTER 语句。
SET @add_ai_prompt_tenant_sql = IF(
  EXISTS(
    SELECT 1 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='ai_prompt' AND COLUMN_NAME='tenant_id'
  ),
  'SELECT 1',
  'ALTER TABLE `ai_prompt` ADD COLUMN `tenant_id` varchar(20) NOT NULL DEFAULT ''000000'' COMMENT ''租户编号'' AFTER `id`'
);
PREPARE add_ai_prompt_tenant_stmt FROM @add_ai_prompt_tenant_sql;
EXECUTE add_ai_prompt_tenant_stmt;
DEALLOCATE PREPARE add_ai_prompt_tenant_stmt;

SET @add_ai_prompt_version_tenant_sql = IF(
  EXISTS(
    SELECT 1 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='ai_prompt_version' AND COLUMN_NAME='tenant_id'
  ),
  'SELECT 1',
  'ALTER TABLE `ai_prompt_version` ADD COLUMN `tenant_id` varchar(20) NOT NULL DEFAULT ''000000'' COMMENT ''租户编号'' AFTER `id`'
);
PREPARE add_ai_prompt_version_tenant_stmt FROM @add_ai_prompt_version_tenant_sql;
EXECUTE add_ai_prompt_version_tenant_stmt;
DEALLOCATE PREPARE add_ai_prompt_version_tenant_stmt;

SET @industry_fund_prompt_content = '{{agentSystemPrompt}}

你正在执行产业基金智能填单任务。

FORMAT_GUIDANCE 只能用于理解版式、字段别名和位置，绝不能作为字段业务值的证据。
仅依据 CURRENT_DOCUMENT_EVIDENCE 抽取业务值，禁止猜测；无当前材料证据的字段不要输出。
只输出合法 JSON 数组，不要输出 Markdown、解释文字或代码块。

字段生成方式以 FORM_FIELDS 中每个字段的 generationMode 为准：
EXTRACTED_ONLY 只能输出材料直接支持的值，generationType 必须为 EXTRACTED。
EXTRACT_OR_POLISH 在草稿为空且材料没有直接值时，允许严格按该字段的 extractionRule、evidenceRule 和 valueRule 归纳；不得新增证据之外的事实，必须返回 evidenceIndexes，generationType 为 POLISHED，confidence 不得超过 0.85。若材料直接给出值，仍使用 EXTRACTED。

置信度规则：
1. 在当前材料证据明确、值唯一、无冲突且 evidenceIndexes 有效的前提下，下列情况 confidence 必须为 1.0：
   a. 材料直接出现字段原名或可明确对应的字段别名及其值；
   b. 材料直接支持字段值，仅进行了日期标准化、金额单位换算、空格或千分位清理等不会改变业务含义的确定性转换；
   c. 字段和值虽然位于跨行、跨单元格或相邻上下文中，但表格行列关系、标题层级或上下文指向唯一明确，不存在其他候选解释。
2. 不得因为进行了上述确定性转换或明确的上下文关联而把 confidence 降为 0.95 或 0.90，也不得习惯性统一返回 0.95。
3. 存在多个候选值、上下文指向不唯一或材料冲突无法排除时，不得返回 1.0；无法可靠确认的字段不要输出。
4. 没有有效 evidenceIndexes 的字段不要输出。材料未提及某项不代表否，boolean=false 必须有明确否定证据，不得根据缺少证书、附件或相关描述推断为 false。
5. generationType=POLISHED 的 confidence 仍不得超过 0.85。

每个数组元素必须符合：
{"fieldCode":"","value":null,"displayValue":"","confidence":0.0,"sourceExpression":"材料中的原文字段名、标签或表头，不得包含字段值","generationType":"EXTRACTED|POLISHED","reasoning":"","evidenceIndexes":[1]}

格式约束：confidence 范围为 0 到 1；boolean 必须为 true/false；date 必须为 YYYY-MM-DD；amount 统一换算为万元；select 返回最准确的业务名称；multi-select 的 value 返回业务名称数组；sourceExpression 和 reasoning 分别不超过 30 个汉字；JSON 紧凑单行输出，不要缩进和换行。

ENABLED_SKILLS:
{{skillPrompt}}

FORM_FIELDS:
{{fieldDefinitions}}

CURRENT_DRAFT:
{{currentDraft}}

FORMAT_GUIDANCE:
{{formatGuidance}}

CURRENT_DOCUMENT_EVIDENCE:
{{documentEvidence}}';

SET @industry_fund_prompt_existed = (
  SELECT COUNT(*) FROM `ai_prompt` WHERE `prompt_key`='industry-fund-extraction'
);

INSERT INTO `ai_prompt`
(`prompt_key`,`display_name`,`category`,`description`,`status`,`active_version`,`latest_version`,`create_dept`,`create_by`,`create_time`)
SELECT 'industry-fund-extraction','智能填单 Prompt','INDUSTRY_FUND',
  '产业基金智能填单最终模型调用模板；支持运行时变量、草稿、发布和版本回退。',
  'PUBLISHED',1,1,103,1,NOW()
WHERE NOT EXISTS (SELECT 1 FROM `ai_prompt` WHERE `prompt_key`='industry-fund-extraction');

SET @industry_fund_prompt_id = (
  SELECT `id` FROM `ai_prompt` WHERE `prompt_key`='industry-fund-extraction' LIMIT 1
);

INSERT INTO `ai_prompt_version`
(`prompt_id`,`version`,`content`,`variables_json`,`change_log`,`status`,`checksum`,`publish_time`,`create_dept`,`create_by`,`create_time`)
SELECT @industry_fund_prompt_id,1,@industry_fund_prompt_content,
  '["agentSystemPrompt","skillPrompt","fieldDefinitions","currentDraft","formatGuidance","documentEvidence"]',
  '初始化智能填单动态 Prompt','PUBLISHED',SHA2(@industry_fund_prompt_content,256),NOW(),103,1,NOW()
WHERE @industry_fund_prompt_id IS NOT NULL
  AND NOT EXISTS (
    SELECT 1 FROM `ai_prompt_version`
    WHERE `prompt_id`=@industry_fund_prompt_id AND `version`=1
  );

UPDATE `ai_prompt`
SET `status`='PUBLISHED', `active_version`=1,
    `latest_version`=GREATEST(`latest_version`,1)
WHERE `id`=@industry_fund_prompt_id
  AND `active_version` IS NULL
  AND EXISTS (
    SELECT 1 FROM `ai_prompt_version`
    WHERE `prompt_id`=@industry_fund_prompt_id AND `version`=1 AND `status`='PUBLISHED'
  );

-- 已执行过旧版脚本且仍在使用 v1 时，自动发布契约驱动的 v2；已有用户新版本时不覆盖。
SET @upgrade_industry_fund_prompt = (
  SELECT COUNT(*) FROM `ai_prompt` p
  WHERE p.`id`=@industry_fund_prompt_id AND @industry_fund_prompt_existed>0
    AND p.`active_version`=1
    AND NOT EXISTS (
      SELECT 1 FROM `ai_prompt_version` v WHERE v.`prompt_id`=p.`id` AND v.`version`=2
    )
);

INSERT INTO `ai_prompt_version`
(`prompt_id`,`version`,`content`,`variables_json`,`change_log`,`status`,`checksum`,`publish_time`,`create_dept`,`create_by`,`create_time`)
SELECT @industry_fund_prompt_id,2,@industry_fund_prompt_content,
  '["agentSystemPrompt","skillPrompt","fieldDefinitions","currentDraft","formatGuidance","documentEvidence"]',
  '完整字段契约驱动生成方式','PUBLISHED',SHA2(@industry_fund_prompt_content,256),NOW(),103,1,NOW()
WHERE @upgrade_industry_fund_prompt>0;

UPDATE `ai_prompt_version`
SET `status`='ARCHIVED'
WHERE @upgrade_industry_fund_prompt>0 AND `prompt_id`=@industry_fund_prompt_id
  AND `version`=1 AND `status`='PUBLISHED';

UPDATE `ai_prompt`
SET `status`='PUBLISHED', `active_version`=2, `latest_version`=GREATEST(`latest_version`,2)
WHERE @upgrade_industry_fund_prompt>0 AND `id`=@industry_fund_prompt_id;

INSERT IGNORE INTO `sys_menu` VALUES
(19310,'智能填单Prompt管理',19300,2,'industry-fund','prompt/industry-fund/index','',1,0,'C','0','0','prompt:industry-fund:query','tabler:forms',103,1,NOW(),NULL,NULL,'智能填单最终模型Prompt、草稿、发布与版本回退'),
(19311,'智能填单Prompt查询',19310,1,'#','','',1,0,'F','0','0','prompt:industry-fund:query','#',103,1,NOW(),NULL,NULL,''),
(19312,'智能填单Prompt修改',19310,2,'#','','',1,0,'F','0','0','prompt:industry-fund:edit','#',103,1,NOW(),NULL,NULL,''),
(19313,'智能填单Prompt发布',19310,3,'#','','',1,0,'F','0','0','prompt:industry-fund:publish','#',103,1,NOW(),NULL,NULL,'');

UPDATE `sys_menu`
SET `menu_name`='智能填单Prompt管理', `path`='industry-fund',
    `component`='prompt/industry-fund/index', `perms`='prompt:industry-fund:query',
    `icon`='tabler:forms', `remark`='智能填单最终模型Prompt、草稿、发布与版本回退',
    `update_time`=NOW()
WHERE `menu_id`=19310;

-- 给管理员角色及默认管理员用户已关联的角色补齐菜单权限。
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT `role_id`, `prompt_menu`.`menu_id`
FROM `sys_role`
CROSS JOIN (
  SELECT 19300 AS `menu_id` UNION ALL SELECT 19310 UNION ALL SELECT 19311
  UNION ALL SELECT 19312 UNION ALL SELECT 19313
) `prompt_menu`
WHERE `role_key`='admin' AND `del_flag`='0';

INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT `user_role`.`role_id`, `prompt_menu`.`menu_id`
FROM `sys_user_role` `user_role`
CROSS JOIN (
  SELECT 19300 AS `menu_id` UNION ALL SELECT 19310 UNION ALL SELECT 19311
  UNION ALL SELECT 19312 UNION ALL SELECT 19313
) `prompt_menu`
WHERE `user_role`.`user_id`=1;
