-- 产业基金智能填单：租户共享知识库与脱敏格式经验。可重复执行。
CREATE TABLE IF NOT EXISTS `industry_fund_shared_knowledge` (
  `id` bigint NOT NULL COMMENT '绑定ID',
  `tenant_id` varchar(20) NOT NULL DEFAULT '000000' COMMENT '租户编号',
  `knowledge_id` bigint NOT NULL COMMENT '共享知识库ID',
  `create_dept` bigint NULL, `create_by` bigint NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by` bigint NULL, `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ifund_shared_kb_tenant` (`tenant_id`),
  UNIQUE KEY `uk_ifund_shared_kb_id` (`tenant_id`,`knowledge_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='产业基金租户共享知识库';

CREATE TABLE IF NOT EXISTS `industry_fund_format_experience` (
  `id` bigint NOT NULL COMMENT '格式经验ID',
  `tenant_id` varchar(20) NOT NULL DEFAULT '000000' COMMENT '租户编号',
  `draft_id` bigint NOT NULL COMMENT '来源填单ID',
  `material_id` bigint NULL COMMENT '来源材料ID',
  `knowledge_id` bigint NOT NULL COMMENT '共享知识库ID',
  `knowledge_attach_id` bigint NULL COMMENT '知识库附件ID',
  `doc_id` varchar(64) NULL COMMENT '向量文档ID',
  `name` varchar(255) NOT NULL COMMENT '经验名称',
  `file_type` varchar(32) NULL COMMENT '来源文件类型',
  `content` longtext NOT NULL COMMENT '脱敏格式经验',
  `status` varchar(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PUBLISHED/DISABLED',
  `published_by` bigint NULL, `published_at` datetime NULL,
  `create_dept` bigint NULL, `create_by` bigint NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by` bigint NULL, `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_ifund_exp_status` (`tenant_id`,`status`),
  KEY `idx_ifund_exp_draft` (`tenant_id`,`draft_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='产业基金脱敏格式经验';

-- 新安装菜单权限。
INSERT IGNORE INTO `sys_menu` VALUES
(19010, '格式经验发布', 19001, 7, '#', '', '', 1, 0, 'F', '0', '0', 'industry:fund:experience:publish', '#', 103, 1, NOW(), NULL, NULL, ''),
(19011, '格式经验删除', 19001, 8, '#', '', '', 1, 0, 'F', '0', '0', 'industry:fund:experience:remove', '#', 103, 1, NOW(), NULL, NULL, '');

-- 旧填单保持原知识库可用；下次上传时自动切换为租户共享知识库。
