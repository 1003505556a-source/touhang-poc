-- 产业基金智能填单下拉码值表。
-- 可在已有环境重复执行；具体码值仅来源于需求方提供的“下拉码值”文件，
-- 由 IndustryFundOptionService 首次访问时从
-- classpath:industry-fund/options-seed.json 自动初始化，不生成需求外选项。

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
  `create_dept` bigint NULL,
  `create_by` bigint NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by` bigint NULL,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `del_flag` char(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_industry_option_field` (`tenant_id`, `field_code`, `status`),
  KEY `idx_industry_option_value` (`tenant_id`, `field_code`, `option_value`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='产业基金表单码值';
