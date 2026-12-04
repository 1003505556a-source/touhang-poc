-- 智能填单 Skill 码值工具的 MCP 地址兜底修复。
-- 用于未完整执行 2026-08-16-industry-fund-mcp-skills.sql 的已有环境。

INSERT INTO `sys_config`
(`config_id`, `tenant_id`, `config_name`, `config_key`, `config_value`, `config_type`,
 `create_dept`, `create_by`, `create_time`, `remark`)
SELECT ids.`next_id`, '000000', '智能填单-码值MCP地址', 'industry.fund.optionMcpUrl',
       'http://127.0.0.1:6039/mcp/industry-fund-options', 'N', 103, 1, NOW(),
       '标准Streamable HTTP MCP地址'
FROM (SELECT COALESCE(MAX(`config_id`), 0) + 1 AS `next_id` FROM `sys_config`) ids
WHERE NOT EXISTS (
    SELECT 1 FROM `sys_config`
    WHERE `tenant_id` = '000000' AND `config_key` = 'industry.fund.optionMcpUrl'
);

-- 已有配置行但值为空时补默认地址；保留用户配置的非空地址。
UPDATE `sys_config`
SET `config_value` = 'http://127.0.0.1:6039/mcp/industry-fund-options',
    `config_name` = '智能填单-码值MCP地址',
    `remark` = '标准Streamable HTTP MCP地址',
    `update_by` = 1,
    `update_time` = NOW()
WHERE `tenant_id` = '000000'
  AND `config_key` = 'industry.fund.optionMcpUrl'
  AND TRIM(COALESCE(`config_value`, '')) = '';

-- 若应用已运行并曾读取过空配置，执行后还需在“参数设置”中刷新缓存，
-- 或重启后端；应用启动前执行则无需额外操作。
