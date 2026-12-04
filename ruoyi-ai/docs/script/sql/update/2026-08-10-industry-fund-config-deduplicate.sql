-- 修复产业基金初始化脚本与管理后台先后配置造成的重复参数。
-- 仅删除固定初始化占位记录，保留管理后台创建且已经填写的配置。
DELETE placeholder
FROM `sys_config` placeholder
WHERE placeholder.`config_id` IN (19010, 19011, 19012, 19013)
  AND EXISTS (
    SELECT 1
    FROM (SELECT `config_id`, `tenant_id`, `config_key` FROM `sys_config`) configured
    WHERE configured.`tenant_id` = placeholder.`tenant_id`
      AND configured.`config_key` = placeholder.`config_key`
      AND configured.`config_id` <> placeholder.`config_id`
  );

-- 系统按 tenant_id + config_key 单条读取，数据库同步保证该业务键唯一。
-- 动态判断索引是否存在，使迁移可以重复执行。
SET @add_config_unique_index = IF(
  EXISTS (
    SELECT 1 FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'sys_config'
      AND index_name = 'uk_sys_config_tenant_key'
  ),
  'SELECT 1',
  'ALTER TABLE `sys_config` ADD UNIQUE KEY `uk_sys_config_tenant_key` (`tenant_id`, `config_key`)'
);
PREPARE add_config_unique_index_stmt FROM @add_config_unique_index;
EXECUTE add_config_unique_index_stmt;
DEALLOCATE PREPARE add_config_unique_index_stmt;
