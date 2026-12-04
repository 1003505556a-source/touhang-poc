-- 智能填单三个固定 Skill 的页签级总体规则升级。
-- 需在字段契约脚本之后执行；可重复执行，规则未变化时不会递增版本。

SET NAMES utf8mb4;

SET @basic_instructions = '负责 basicInfo 页签全部字段。逐字段遵守完整字段契约，仅使用当前填单材料中的可定位证据；证据不足的字段不输出。除投资亮点允许在证据支持下归纳并标记为 POLISHED 外，其他字段只做原文抽取，不得补造、推断或跨字段替代。下拉及多选字段先提取业务名称，再调用本 Skill 声明的 option-dictionary 工具通过 MCP 查询和匹配系统码值，禁止猜测或直接生成 ID。industryType、departmentId、regionCode 是 tree-select：按 parentValue 展示父子树并保存最终节点 value；其他下拉仍使用普通平铺选择。页面展示 label 中文名称，草稿保存和 JSON 导出只使用 value 码值。';
SET @investment_instructions = '负责 investment 页签全部字段。逐字段遵守完整字段契约，仅使用当前填单材料中的可定位证据；证据不足的字段不输出。严格区分协议金额、累计投资、累计回收、退出本金、剩余本金、估值和公允价值等业务口径，不得跨字段替代、自行计算或反推。金额仅做元、万元等数量级换算并保留原币种口径，比例返回不带百分号的数值，日期按字段契约输出。币种等下拉字段必须调用本 Skill 声明的 option-dictionary 工具通过 MCP 查询和匹配系统码值；对应字段使用普通平铺下拉，页面展示 label 中文名称，草稿保存和 JSON 导出只使用 value 码值。';
SET @selection_instructions = '负责 selection 页签全部字段。逐字段遵守完整字段契约，仅使用当前填单材料中的证书、政府名单、认定文件或正式结论。明确肯定时返回 true，明确否定时返回 false；没有相关证据时不输出，不得把缺少证据当作 false。禁止根据企业名称、行业、规模、估值、专利或成长性推断资质。未被结构化字段覆盖的其他明确资质写入其他说明，并附可定位证据。';

SET @basic_changed = (
  SELECT COUNT(*) FROM `industry_fund_skill`
  WHERE `tenant_id`='000000' AND `skill_code`='industry-fund-basic-info'
    AND `instructions`<>@basic_instructions
);
UPDATE `industry_fund_skill`
SET `instructions`=@basic_instructions, `version_no`=`version_no`+1, `update_time`=NOW()
WHERE `tenant_id`='000000' AND `skill_code`='industry-fund-basic-info'
  AND `instructions`<>@basic_instructions;

SET @investment_changed = (
  SELECT COUNT(*) FROM `industry_fund_skill`
  WHERE `tenant_id`='000000' AND `skill_code`='industry-fund-investment'
    AND `instructions`<>@investment_instructions
);
UPDATE `industry_fund_skill`
SET `instructions`=@investment_instructions, `version_no`=`version_no`+1, `update_time`=NOW()
WHERE `tenant_id`='000000' AND `skill_code`='industry-fund-investment'
  AND `instructions`<>@investment_instructions;

SET @selection_changed = (
  SELECT COUNT(*) FROM `industry_fund_skill`
  WHERE `tenant_id`='000000' AND `skill_code`='industry-fund-enterprise-selection'
    AND `instructions`<>@selection_instructions
);
UPDATE `industry_fund_skill`
SET `instructions`=@selection_instructions, `version_no`=`version_no`+1, `update_time`=NOW()
WHERE `tenant_id`='000000' AND `skill_code`='industry-fund-enterprise-selection'
  AND `instructions`<>@selection_instructions;

INSERT IGNORE INTO `industry_fund_skill_version`
(`id`,`tenant_id`,`skill_id`,`version_no`,`snapshot_json`,`change_note`,`create_dept`,`create_by`,`create_time`)
SELECT 19510,s.`tenant_id`,s.`id`,s.`version_no`,
  JSON_OBJECT('id',s.id,'skillCode',s.skill_code,'title',s.title,'sectionKey',s.section_key,
    'fieldCodes',CAST(s.field_codes_json AS JSON),'fieldContracts',CAST(s.field_contracts_json AS JSON),
    'tools',CAST(s.tools_json AS JSON),'instructions',s.instructions,'sortOrder',s.sort_order,
    'status',s.status,'versionNo',s.version_no),
  '升级基本信息页签级总体规则',103,1,NOW()
FROM `industry_fund_skill` s
WHERE @basic_changed>0 AND s.`tenant_id`='000000' AND s.`skill_code`='industry-fund-basic-info';

INSERT IGNORE INTO `industry_fund_skill_version`
(`id`,`tenant_id`,`skill_id`,`version_no`,`snapshot_json`,`change_note`,`create_dept`,`create_by`,`create_time`)
SELECT 19511,s.`tenant_id`,s.`id`,s.`version_no`,
  JSON_OBJECT('id',s.id,'skillCode',s.skill_code,'title',s.title,'sectionKey',s.section_key,
    'fieldCodes',CAST(s.field_codes_json AS JSON),'fieldContracts',CAST(s.field_contracts_json AS JSON),
    'tools',CAST(s.tools_json AS JSON),'instructions',s.instructions,'sortOrder',s.sort_order,
    'status',s.status,'versionNo',s.version_no),
  '升级投资情况页签级总体规则',103,1,NOW()
FROM `industry_fund_skill` s
WHERE @investment_changed>0 AND s.`tenant_id`='000000' AND s.`skill_code`='industry-fund-investment';

INSERT IGNORE INTO `industry_fund_skill_version`
(`id`,`tenant_id`,`skill_id`,`version_no`,`snapshot_json`,`change_note`,`create_dept`,`create_by`,`create_time`)
SELECT 19512,s.`tenant_id`,s.`id`,s.`version_no`,
  JSON_OBJECT('id',s.id,'skillCode',s.skill_code,'title',s.title,'sectionKey',s.section_key,
    'fieldCodes',CAST(s.field_codes_json AS JSON),'fieldContracts',CAST(s.field_contracts_json AS JSON),
    'tools',CAST(s.tools_json AS JSON),'instructions',s.instructions,'sortOrder',s.sort_order,
    'status',s.status,'versionNo',s.version_no),
  '升级企业评选页签级总体规则',103,1,NOW()
FROM `industry_fund_skill` s
WHERE @selection_changed>0 AND s.`tenant_id`='000000' AND s.`skill_code`='industry-fund-enterprise-selection';
