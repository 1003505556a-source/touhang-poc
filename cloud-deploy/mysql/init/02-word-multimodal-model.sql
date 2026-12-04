-- Word/PDF 多模态解析统一使用后台当前启用的千问模型。
-- 放在主数据导入脚本之后执行，避免旧导出中的已下线模型名称覆盖配置。
UPDATE `sys_config`
SET `config_value` = 'qwen3.5-27b',
    `update_time` = NOW()
WHERE `tenant_id` = '000000'
  AND `config_key` = 'industry.fund.visionModel';
