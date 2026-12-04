-- 智能填单三个固定 Skill 的完整字段契约和 MCP 工具绑定。
-- 覆盖基本信息 23 个字段、投资情况 14 个字段、企业评选 11 个字段，共 48 个可识别业务字段。
-- 可重复执行：仅在契约或工具尚未初始化时写入，不覆盖管理端后续修改的版本。

SET NAMES utf8mb4;

SET @schema_name = DATABASE();
SET @sql = IF(EXISTS(
  SELECT 1 FROM information_schema.columns
  WHERE table_schema=@schema_name AND table_name='industry_fund_skill' AND column_name='field_contracts_json'
), 'SELECT 1',
  'ALTER TABLE `industry_fund_skill` ADD COLUMN `field_contracts_json` longtext NULL COMMENT ''完整字段契约JSON'' AFTER `field_codes_json`');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(EXISTS(
  SELECT 1 FROM information_schema.columns
  WHERE table_schema=@schema_name AND table_name='industry_fund_skill' AND column_name='tools_json'
), 'SELECT 1',
  'ALTER TABLE `industry_fund_skill` ADD COLUMN `tools_json` longtext NULL COMMENT ''Skill工具与MCP绑定JSON'' AFTER `field_contracts_json`');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

CREATE TEMPORARY TABLE IF NOT EXISTS `tmp_industry_fund_field_contract` (
  `skill_code` varchar(128) NOT NULL,
  `sort_no` int NOT NULL,
  `field_code` varchar(128) NOT NULL,
  `label` varchar(200) NOT NULL,
  `field_type` varchar(32) NOT NULL,
  `required_flag` tinyint NOT NULL DEFAULT 0,
  `readonly_flag` tinyint NOT NULL DEFAULT 0,
  `unit_name` varchar(32) NULL,
  `aliases_json` json NOT NULL,
  PRIMARY KEY (`skill_code`,`field_code`)
);
TRUNCATE TABLE `tmp_industry_fund_field_contract`;

INSERT INTO `tmp_industry_fund_field_contract`
(`skill_code`,`sort_no`,`field_code`,`label`,`field_type`,`required_flag`,`readonly_flag`,`unit_name`,`aliases_json`) VALUES
('industry-fund-basic-info',1,'companyId','被投企业','select',1,0,NULL,JSON_ARRAY('被投企业','标的企业','公司全称','企业名称')),
('industry-fund-basic-info',2,'fundId','出资主体','multi-select',1,0,NULL,JSON_ARRAY('出资主体','投资主体','基金名称','出资基金')),
('industry-fund-basic-info',3,'investmentRound','投资轮次','select',1,0,NULL,JSON_ARRAY('投资轮次','融资轮次','本轮融资','轮次')),
('industry-fund-basic-info',4,'projectName','项目名称','text',1,0,NULL,JSON_ARRAY('项目名称','投资项目','项目标题')),
('industry-fund-basic-info',5,'projectState','项目状态','select',1,0,NULL,JSON_ARRAY('项目状态','项目阶段','投资状态')),
('industry-fund-basic-info',6,'enterpriseStage','企业所属阶段','select',0,0,NULL,JSON_ARRAY('企业所属阶段','企业阶段','发展阶段','成长阶段')),
('industry-fund-basic-info',7,'projectActive','项目活跃状态','select',0,0,NULL,JSON_ARRAY('项目活跃状态','活跃状态','项目活跃度')),
('industry-fund-basic-info',8,'creditCode','统一社会信用代码','text',0,1,NULL,JSON_ARRAY('统一社会信用代码','信用代码','统一信用代码')),
('industry-fund-basic-info',9,'isOverseaInvest','是否境外投资','boolean',0,0,NULL,JSON_ARRAY('是否境外投资','境外投资','海外投资')),
('industry-fund-basic-info',10,'isInvestProject','是否为招商项目','boolean',0,0,NULL,JSON_ARRAY('是否为招商项目','是否招商项目','招商引资项目')),
('industry-fund-basic-info',11,'projectSource','项目来源','select',0,0,NULL,JSON_ARRAY('项目来源','项目获取渠道','推荐来源')),
('industry-fund-basic-info',12,'industryType','内部行业分类','tree-select',0,0,NULL,JSON_ARRAY('内部行业分类','行业分类','所属行业','主营行业')),
('industry-fund-basic-info',13,'sourceOfSubjectMatter','标的来源','select',0,0,NULL,JSON_ARRAY('标的来源','标的企业来源','标的获取方式')),
('industry-fund-basic-info',14,'projectLeader','项目组长','select',1,0,NULL,JSON_ARRAY('项目组长','项目负责人','项目经理')),
('industry-fund-basic-info',15,'memberList','项目成员','multi-select',0,0,NULL,JSON_ARRAY('项目成员','项目组成员','团队成员')),
('industry-fund-basic-info',16,'departmentId','所属部门','tree-select',0,0,NULL,JSON_ARRAY('所属部门','承办部门','责任部门')),
('industry-fund-basic-info',17,'riskControlId','风控经办人','select',0,0,NULL,JSON_ARRAY('风控经办人','风控负责人','风控人员')),
('industry-fund-basic-info',18,'socialInvestmentAmt','社会资本出资金额','amount',0,0,'万元',JSON_ARRAY('社会资本出资金额','社会资本出资','社会出资额')),
('industry-fund-basic-info',19,'regionCode','省市区','tree-select',0,0,NULL,JSON_ARRAY('省市区','所属地区','注册地','所在地')),
('industry-fund-basic-info',20,'businessSummary','业务简述','textarea',0,0,NULL,JSON_ARRAY('业务简述','主营业务','公司业务','业务概况')),
('industry-fund-basic-info',21,'companyAbbreviation','公司简介','textarea',0,0,NULL,JSON_ARRAY('公司简介','企业简介','公司概况','企业概况')),
('industry-fund-basic-info',22,'investmentHighlights','投资亮点','textarea',0,0,NULL,JSON_ARRAY('投资亮点','项目亮点','投资价值','核心优势')),
('industry-fund-basic-info',23,'projectRemark','项目备注','textarea',0,0,NULL,JSON_ARRAY('项目备注','项目说明','备注','其他说明')),
('industry-fund-investment',1,'agreementDate','协议签署时间','date',0,0,NULL,JSON_ARRAY('协议签署时间','协议签署日期','签约日期')),
('industry-fund-investment',2,'agreementAmount','协议认缴投资金额','amount',0,0,'万元',JSON_ARRAY('协议认缴投资金额','协议金额','认缴投资额','签约金额')),
('industry-fund-investment',3,'preInvestmentValuation','投前估值','amount',0,0,'万元',JSON_ARRAY('投前估值','投资前估值','Pre-money 估值')),
('industry-fund-investment',4,'postInvestmentValuation','投后估值','amount',0,0,'万元',JSON_ARRAY('投后估值','投资后估值','Post-money 估值')),
('industry-fund-investment',5,'latestInvestmentValuation','最新估值','amount',0,0,'万元',JSON_ARRAY('最新估值','最近估值','当前估值','估值更新')),
('industry-fund-investment',6,'ccy','币种','select',0,0,NULL,JSON_ARRAY('币种','货币','币别','金额单位')),
('industry-fund-investment',7,'firstInvestmentDate','投资时间','date',0,0,NULL,JSON_ARRAY('投资时间','首次投资日期','首投日期','交割日期')),
('industry-fund-investment',8,'totalInvestment','累计投资款','amount',0,0,'万元',JSON_ARRAY('累计投资款','累计投资金额','累计实缴','已投金额')),
('industry-fund-investment',9,'totalRecovered','累计回收金额','amount',0,0,'万元',JSON_ARRAY('累计回收金额','已回收金额','累计收回','回收款')),
('industry-fund-investment',10,'exitAmount','退出本金','amount',0,0,'万元',JSON_ARRAY('退出本金','已退出本金','回收本金')),
('industry-fund-investment',11,'remainAmount','剩余本金','amount',0,0,'万元',JSON_ARRAY('剩余本金','未退出本金','存量本金')),
('industry-fund-investment',12,'fairValue','未实现公允价值','amount',0,0,'万元',JSON_ARRAY('未实现公允价值','公允价值','期末公允价值','账面公允价值')),
('industry-fund-investment',13,'latestRatio','最新持股比例','number',0,0,'%',JSON_ARRAY('最新持股比例','持股比例','持股比例','股权比例')),
('industry-fund-investment',14,'contributionRemark','出资情况备注','textarea',0,0,NULL,JSON_ARRAY('出资情况备注','出资说明','投资备注','交割说明')),
('industry-fund-enterprise-selection',1,'isStartupTech','是否属于初创科技型企业','boolean',0,0,NULL,JSON_ARRAY('初创科技型企业','初创科技企业')),
('industry-fund-enterprise-selection',2,'isSpecializedRefined','是否为“专精特新”企业','boolean',0,0,NULL,JSON_ARRAY('专精特新企业','专精特新','小巨人企业')),
('industry-fund-enterprise-selection',3,'isUnicorn','是否为“独角兽”企业','boolean',0,0,NULL,JSON_ARRAY('独角兽企业','独角兽名单','独角兽')),
('industry-fund-enterprise-selection',4,'isPotentialUnicorn','是否为潜在“独角兽”企业','boolean',0,0,NULL,JSON_ARRAY('潜在独角兽企业','准独角兽','潜在独角兽')),
('industry-fund-enterprise-selection',5,'isTalentPlan','是否人才计划项目','boolean',0,0,NULL,JSON_ARRAY('人才计划项目','人才项目','人才计划')),
('industry-fund-enterprise-selection',6,'isHighNewTech','是否高新技术企业','boolean',0,0,NULL,JSON_ARRAY('高新技术企业','高企证书','国家高新技术企业')),
('industry-fund-enterprise-selection',7,'isBelongMinorEnterprise','是否属于科技型中小企业','boolean',0,0,NULL,JSON_ARRAY('科技型中小企业','科技中小企业','入库编号')),
('industry-fund-enterprise-selection',8,'isGazelle','是否为瞪羚企业','boolean',0,0,NULL,JSON_ARRAY('瞪羚企业','瞪羚名单','瞪羚')),
('industry-fund-enterprise-selection',9,'isAlevelTaxpayer','是否为A级纳税人','boolean',0,0,NULL,JSON_ARRAY('A级纳税人','纳税信用A级','纳税信用等级')),
('industry-fund-enterprise-selection',10,'isEnjoyNationalFinancial','是否享受国家财税政策','boolean',0,0,NULL,JSON_ARRAY('享受国家财税政策','财税优惠','国家税收优惠','财政扶持')),
('industry-fund-enterprise-selection',11,'otherDesc','其他说明','textarea',0,0,NULL,JSON_ARRAY('其他说明','其他资质','其他认定','其他荣誉'));

SET @direct_evidence_rule = '必须有当前填单材料中可定位的原文、表格或正式结论支持，并返回有效 evidenceIndexes；无证据不输出。';
SET @selection_evidence_rule = '必须有当前填单材料中的证书、政府名单、认定文件、正式通知或明确否定结论，并返回有效 evidenceIndexes；不得根据企业名称、行业、规模、估值、专利或成长性推断。';
SET @option_extract_rule = '先从材料抽取最准确的业务名称，再调用本 Skill 声明的码值 MCP 工具查询和匹配，不得猜测或直接生成 ID。';
SET @option_value_rule = 'value 保存 MCP 返回的码值，displayValue 保存对应中文名称；无唯一匹配时不自动回填。';
SET @multi_option_value_rule = 'value 保存 MCP 返回的码值数组，displayValue 保存对应中文名称；按材料顺序去重。';
SET @boolean_rule = '只有材料明确肯定时返回 true，明确否定时返回 false；未提及不等于 false。';
SET @amount_rule = '返回不含千分位和单位的数值，统一换算为万元；保留原币种口径，不自行计算或反推。';
SET @date_rule = '仅对材料中明确日期做确定性标准化，返回 YYYY-MM-DD；日不明确时不猜测。';
SET @text_rule = '仅抽取材料明确记载的值，允许去除无意义空格和标点，不得改写或补造业务含义。';
SET @text_value_rule = '返回去除首尾空白后的中文或原文值，不自行补全缺失信息。';

SET SESSION group_concat_max_len = 1048576;

SELECT JSON_ARRAYAGG(`field_code`) INTO @basic_fields FROM (
  SELECT `field_code` FROM `tmp_industry_fund_field_contract`
  WHERE `skill_code`='industry-fund-basic-info' ORDER BY `sort_no`
) ordered_basic_fields;
SELECT JSON_ARRAYAGG(`field_code`) INTO @investment_fields FROM (
  SELECT `field_code` FROM `tmp_industry_fund_field_contract`
  WHERE `skill_code`='industry-fund-investment' ORDER BY `sort_no`
) ordered_investment_fields;
SELECT JSON_ARRAYAGG(`field_code`) INTO @selection_fields FROM (
  SELECT `field_code` FROM `tmp_industry_fund_field_contract`
  WHERE `skill_code`='industry-fund-enterprise-selection' ORDER BY `sort_no`
) ordered_selection_fields;

SELECT JSON_ARRAYAGG(JSON_OBJECT(
  'fieldCode',`field_code`,'label',`label`,'type',`field_type`,
  'required',IF(`required_flag`=1,JSON_EXTRACT('true','$'),JSON_EXTRACT('false','$')),
  'readonly',IF(`readonly_flag`=1,JSON_EXTRACT('true','$'),JSON_EXTRACT('false','$')),
  'hidden',JSON_EXTRACT('false','$'),'unit',`unit_name`,'aliases',`aliases_json`,
  'description',CONCAT(`label`,'字段，按对应页面的业务口径抽取，禁止使用其他字段替代。'),
  'extractionRule',CASE
    WHEN `field_code`='investmentHighlights' THEN '材料有直接表述时原文抽取；草稿为空且材料无直接亮点时，可仅基于可定位证据归纳，不得新增事实。'
    WHEN `field_type` IN ('select','multi-select','tree-select') THEN @option_extract_rule
    WHEN `field_type`='boolean' THEN @boolean_rule
    WHEN `field_type`='date' THEN @date_rule
    WHEN `field_type`='amount' THEN '仅抽取与当前字段同一业务口径的金额，不得跨字段替代、自行计算或反推。'
    WHEN `field_code`='latestRatio' THEN '存在多个时点时仅选取基准日最新且指向唯一的持股比例，不得根据金额和估值反推。'
    ELSE @text_rule END,
  'evidenceRule',IF(`skill_code`='industry-fund-enterprise-selection',@selection_evidence_rule,@direct_evidence_rule),
  'valueRule',CASE
    WHEN `field_type` IN ('select','tree-select') THEN @option_value_rule
    WHEN `field_type`='multi-select' THEN @multi_option_value_rule
    WHEN `field_type`='boolean' THEN '仅返回 true 或 false。'
    WHEN `field_type`='date' THEN @date_rule
    WHEN `field_type`='amount' THEN @amount_rule
    WHEN `field_code`='latestRatio' THEN '返回不带百分号的数值，例如 18.50% 返回 18.50。'
    WHEN `field_code`='investmentHighlights' THEN '直接抽取时 generationType=EXTRACTED；归纳时 generationType=POLISHED 且 confidence 不超过 0.85。'
    ELSE @text_value_rule END,
  'generationMode',IF(`field_code`='investmentHighlights','EXTRACT_OR_POLISH','EXTRACTED_ONLY'),
  'toolCode',IF(`field_type` IN ('select','multi-select','tree-select'),'option-dictionary',NULL)
)) INTO @basic_contracts FROM (
  SELECT * FROM `tmp_industry_fund_field_contract`
  WHERE `skill_code`='industry-fund-basic-info' ORDER BY `sort_no`
) ordered_basic_contracts;

SELECT JSON_ARRAYAGG(JSON_OBJECT(
  'fieldCode',`field_code`,'label',`label`,'type',`field_type`,
  'required',IF(`required_flag`=1,JSON_EXTRACT('true','$'),JSON_EXTRACT('false','$')),
  'readonly',IF(`readonly_flag`=1,JSON_EXTRACT('true','$'),JSON_EXTRACT('false','$')),
  'hidden',JSON_EXTRACT('false','$'),'unit',`unit_name`,'aliases',`aliases_json`,
  'description',CONCAT(`label`,'字段，按对应页面的业务口径抽取，禁止使用其他字段替代。'),
  'extractionRule',CASE
    WHEN `field_type`='select' THEN @option_extract_rule
    WHEN `field_type`='date' THEN @date_rule
    WHEN `field_type`='amount' THEN '仅抽取与当前字段同一业务口径的金额，不得跨字段替代、自行计算或反推。'
    WHEN `field_code`='latestRatio' THEN '存在多个时点时仅选取基准日最新且指向唯一的持股比例，不得根据金额和估值反推。'
    ELSE @text_rule END,
  'evidenceRule',@direct_evidence_rule,
  'valueRule',CASE
    WHEN `field_type`='select' THEN @option_value_rule
    WHEN `field_type`='date' THEN @date_rule
    WHEN `field_type`='amount' THEN @amount_rule
    WHEN `field_code`='latestRatio' THEN '返回不带百分号的数值，例如 18.50% 返回 18.50。'
    ELSE @text_value_rule END,
  'generationMode','EXTRACTED_ONLY',
  'toolCode',IF(`field_type`='select','option-dictionary',NULL)
)) INTO @investment_contracts FROM (
  SELECT * FROM `tmp_industry_fund_field_contract`
  WHERE `skill_code`='industry-fund-investment' ORDER BY `sort_no`
) ordered_investment_contracts;

SELECT JSON_ARRAYAGG(JSON_OBJECT(
  'fieldCode',`field_code`,'label',`label`,'type',`field_type`,
  'required',JSON_EXTRACT('false','$'),'readonly',JSON_EXTRACT('false','$'),
  'hidden',JSON_EXTRACT('false','$'),'unit',`unit_name`,'aliases',`aliases_json`,
  'description',CONCAT(`label`,'字段，仅按正式资质或评选证据抽取。'),
  'extractionRule',IF(`field_type`='boolean',@boolean_rule,'仅抽取未被其他评选字段覆盖的明确资质、名单、荣誉或认定结论。'),
  'evidenceRule',@selection_evidence_rule,
  'valueRule',IF(`field_type`='boolean','仅返回 true 或 false。',@text_value_rule),
  'generationMode','EXTRACTED_ONLY','toolCode',NULL
)) INTO @selection_contracts FROM (
  SELECT * FROM `tmp_industry_fund_field_contract`
  WHERE `skill_code`='industry-fund-enterprise-selection' ORDER BY `sort_no`
) ordered_selection_contracts;

SELECT JSON_ARRAYAGG(`field_code`) INTO @basic_option_fields FROM (
  SELECT `field_code` FROM `tmp_industry_fund_field_contract`
  WHERE `skill_code`='industry-fund-basic-info' AND `field_type` IN ('select','multi-select','tree-select') ORDER BY `sort_no`
) ordered_basic_option_fields;
SET @basic_tools = JSON_ARRAY(JSON_OBJECT(
  'toolCode','option-dictionary','name','基本信息码值查询与匹配','type','MCP',
  'mcpServerConfigKey','industry.fund.optionMcpUrl','queryToolName','query_industry_fund_options',
  'matchToolName','match_industry_fund_options','fieldCodes',CAST(@basic_option_fields AS JSON),
  'instructions','先查询候选项，再按业务名称和别名匹配。对应字段使用普通平铺下拉；最终 value 使用码值，displayValue 使用中文名称。'
));
SET @investment_tools = JSON_ARRAY(JSON_OBJECT(
  'toolCode','option-dictionary','name','投资情况码值查询与匹配','type','MCP',
  'mcpServerConfigKey','industry.fund.optionMcpUrl','queryToolName','query_industry_fund_options',
  'matchToolName','match_industry_fund_options','fieldCodes',JSON_ARRAY('ccy'),
  'instructions','先查询币种候选项，再匹配业务名称。对应字段使用普通平铺下拉；最终 value 使用码值，displayValue 使用中文名称。'
));
SET @selection_tools = JSON_ARRAY();

SET @basic_changed = (
  SELECT COUNT(*) FROM `industry_fund_skill`
  WHERE `tenant_id`='000000' AND `skill_code`='industry-fund-basic-info'
    AND (NULLIF(TRIM(`field_contracts_json`),'') IS NULL OR `field_contracts_json`='[]'
      OR NULLIF(TRIM(`tools_json`),'') IS NULL OR `tools_json`='[]')
);
UPDATE `industry_fund_skill`
SET `field_codes_json`=CAST(@basic_fields AS CHAR CHARACTER SET utf8mb4),
    `field_contracts_json`=CAST(@basic_contracts AS CHAR CHARACTER SET utf8mb4),
    `tools_json`=CAST(@basic_tools AS CHAR CHARACTER SET utf8mb4),
    `version_no`=`version_no`+1, `update_time`=NOW()
WHERE `tenant_id`='000000' AND `skill_code`='industry-fund-basic-info' AND @basic_changed>0;

SET @investment_changed = (
  SELECT COUNT(*) FROM `industry_fund_skill`
  WHERE `tenant_id`='000000' AND `skill_code`='industry-fund-investment'
    AND (NULLIF(TRIM(`field_contracts_json`),'') IS NULL OR `field_contracts_json`='[]'
      OR NULLIF(TRIM(`tools_json`),'') IS NULL OR `tools_json`='[]')
);
UPDATE `industry_fund_skill`
SET `field_codes_json`=CAST(@investment_fields AS CHAR CHARACTER SET utf8mb4),
    `field_contracts_json`=CAST(@investment_contracts AS CHAR CHARACTER SET utf8mb4),
    `tools_json`=CAST(@investment_tools AS CHAR CHARACTER SET utf8mb4),
    `version_no`=`version_no`+1, `update_time`=NOW()
WHERE `tenant_id`='000000' AND `skill_code`='industry-fund-investment' AND @investment_changed>0;

SET @selection_changed = (
  SELECT COUNT(*) FROM `industry_fund_skill`
  WHERE `tenant_id`='000000' AND `skill_code`='industry-fund-enterprise-selection'
    AND (NULLIF(TRIM(`field_contracts_json`),'') IS NULL OR `field_contracts_json`='[]')
);
UPDATE `industry_fund_skill`
SET `field_codes_json`=CAST(@selection_fields AS CHAR CHARACTER SET utf8mb4),
    `field_contracts_json`=CAST(@selection_contracts AS CHAR CHARACTER SET utf8mb4),
    `tools_json`=CAST(@selection_tools AS CHAR CHARACTER SET utf8mb4),
    `version_no`=`version_no`+1, `update_time`=NOW()
WHERE `tenant_id`='000000' AND `skill_code`='industry-fund-enterprise-selection' AND @selection_changed>0;

INSERT IGNORE INTO `industry_fund_skill_version`
(`id`,`tenant_id`,`skill_id`,`version_no`,`snapshot_json`,`change_note`,`create_dept`,`create_by`,`create_time`)
SELECT 19501,s.`tenant_id`,s.`id`,s.`version_no`,
  JSON_OBJECT('id',s.id,'skillCode',s.skill_code,'title',s.title,'sectionKey',s.section_key,
    'fieldCodes',CAST(s.field_codes_json AS JSON),'fieldContracts',CAST(s.field_contracts_json AS JSON),
    'tools',CAST(s.tools_json AS JSON),'instructions',s.instructions,'sortOrder',s.sort_order,
    'status',s.status,'versionNo',s.version_no),
  '初始化基本信息全字段契约与MCP工具',103,1,NOW()
FROM `industry_fund_skill` s
WHERE @basic_changed>0 AND s.`tenant_id`='000000' AND s.`skill_code`='industry-fund-basic-info';

INSERT IGNORE INTO `industry_fund_skill_version`
(`id`,`tenant_id`,`skill_id`,`version_no`,`snapshot_json`,`change_note`,`create_dept`,`create_by`,`create_time`)
SELECT 19502,s.`tenant_id`,s.`id`,s.`version_no`,
  JSON_OBJECT('id',s.id,'skillCode',s.skill_code,'title',s.title,'sectionKey',s.section_key,
    'fieldCodes',CAST(s.field_codes_json AS JSON),'fieldContracts',CAST(s.field_contracts_json AS JSON),
    'tools',CAST(s.tools_json AS JSON),'instructions',s.instructions,'sortOrder',s.sort_order,
    'status',s.status,'versionNo',s.version_no),
  '初始化投资情况全字段契约与MCP工具',103,1,NOW()
FROM `industry_fund_skill` s
WHERE @investment_changed>0 AND s.`tenant_id`='000000' AND s.`skill_code`='industry-fund-investment';

INSERT IGNORE INTO `industry_fund_skill_version`
(`id`,`tenant_id`,`skill_id`,`version_no`,`snapshot_json`,`change_note`,`create_dept`,`create_by`,`create_time`)
SELECT 19503,s.`tenant_id`,s.`id`,s.`version_no`,
  JSON_OBJECT('id',s.id,'skillCode',s.skill_code,'title',s.title,'sectionKey',s.section_key,
    'fieldCodes',CAST(s.field_codes_json AS JSON),'fieldContracts',CAST(s.field_contracts_json AS JSON),
    'tools',CAST(s.tools_json AS JSON),'instructions',s.instructions,'sortOrder',s.sort_order,
    'status',s.status,'versionNo',s.version_no),
  '初始化企业评选全字段契约',103,1,NOW()
FROM `industry_fund_skill` s
WHERE @selection_changed>0 AND s.`tenant_id`='000000' AND s.`skill_code`='industry-fund-enterprise-selection';

DROP TEMPORARY TABLE IF EXISTS `tmp_industry_fund_field_contract`;
