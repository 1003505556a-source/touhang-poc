-- 更新智能填单置信度规则：确定性转换及明确的跨行/跨单元格关联按 100% 处理。
-- 可重复执行；若该内容版本已存在，则不会覆盖用户后续维护的 Prompt。

SET NAMES utf8mb4;

SET @industry_fund_confidence_prompt_content = '{{agentSystemPrompt}}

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

SET @industry_fund_prompt_id = (
  SELECT `id` FROM `ai_prompt` WHERE `prompt_key`='industry-fund-extraction' LIMIT 1
);
SET @industry_fund_confidence_checksum = SHA2(@industry_fund_confidence_prompt_content,256);
SET @industry_fund_confidence_upgrade = (
  SELECT COUNT(*)
  FROM `ai_prompt`
  WHERE `id`=@industry_fund_prompt_id
    AND NOT EXISTS (
      SELECT 1 FROM `ai_prompt_version`
      WHERE `prompt_id`=@industry_fund_prompt_id
        AND `checksum`=@industry_fund_confidence_checksum
    )
);
SET @industry_fund_confidence_version = (
  SELECT COALESCE(`latest_version`,0) + 1
  FROM `ai_prompt`
  WHERE `id`=@industry_fund_prompt_id
);

START TRANSACTION;

UPDATE `ai_prompt_version`
SET `status`='ARCHIVED'
WHERE @industry_fund_confidence_upgrade>0
  AND `prompt_id`=@industry_fund_prompt_id
  AND `status`='PUBLISHED';

INSERT INTO `ai_prompt_version`
(`prompt_id`,`version`,`content`,`variables_json`,`change_log`,`status`,`checksum`,`publish_time`,`create_dept`,`create_by`,`create_time`)
SELECT @industry_fund_prompt_id,@industry_fund_confidence_version,
  @industry_fund_confidence_prompt_content,
  '["agentSystemPrompt","skillPrompt","fieldDefinitions","currentDraft","formatGuidance","documentEvidence"]',
  '确定性转换及明确上下文关联按100%置信度处理',
  'PUBLISHED',@industry_fund_confidence_checksum,NOW(),103,1,NOW()
WHERE @industry_fund_confidence_upgrade>0;

UPDATE `ai_prompt`
SET `status`='PUBLISHED',
    `active_version`=@industry_fund_confidence_version,
    `latest_version`=@industry_fund_confidence_version
WHERE @industry_fund_confidence_upgrade>0
  AND `id`=@industry_fund_prompt_id;

COMMIT;
