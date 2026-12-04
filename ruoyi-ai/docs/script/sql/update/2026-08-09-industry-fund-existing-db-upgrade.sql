-- 仅用于已经执行过旧版产业基金脚本的数据库。
-- 新环境直接执行 2026-08-09-industry-fund-smart-form.sql 即可。

DROP PROCEDURE IF EXISTS `upgrade_industry_fund_columns`;

-- 修复旧环境中参数化详情路由被当作普通菜单展示，点击后会将字面量 :id 传给后台。
UPDATE `sys_menu`
SET `visible` = '1', `status` = '0', `path` = 'smart-form/edit/:id',
    `component` = 'industry-fund/form/index', `update_time` = NOW()
WHERE `menu_id` = 19008;
DELIMITER $$
CREATE PROCEDURE `upgrade_industry_fund_columns`()
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'industry_fund_form_draft'
      AND COLUMN_NAME = 'project_knowledge_id'
  ) THEN
    ALTER TABLE `industry_fund_form_draft`
      ADD COLUMN `project_knowledge_id` bigint NULL COMMENT '项目材料专属知识库ID' AFTER `project_name`;
  END IF;

  IF NOT EXISTS (
    SELECT 1 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'industry_fund_material'
      AND COLUMN_NAME = 'knowledge_attach_id'
  ) THEN
    ALTER TABLE `industry_fund_material`
      ADD COLUMN `knowledge_attach_id` bigint NULL COMMENT '知识库附件ID' AFTER `knowledge_id`;
  END IF;
END$$
DELIMITER ;
CALL `upgrade_industry_fund_columns`();
DROP PROCEDURE IF EXISTS `upgrade_industry_fund_columns`;
