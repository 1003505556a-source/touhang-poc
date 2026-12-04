-- 修复已发布 Prompt 被保存为渲染结果（运行变量变成 NULL）后，智能填单无识别结果的问题。
-- 变量保持非必填；仅在当前激活版本缺少上下文占位符时，从最近的完整历史版本创建新版本并发布。

SET NAMES utf8mb4;

SET @industry_fund_prompt_id = (
  SELECT `id` FROM `ai_prompt` WHERE `prompt_key`='industry-fund-extraction' LIMIT 1
);

SET @industry_fund_context_source_version = (
  SELECT MAX(`version`)
  FROM `ai_prompt_version`
  WHERE `prompt_id`=@industry_fund_prompt_id
    AND LOCATE('{{agentSystemPrompt}}',`content`)>0
    AND LOCATE('{{skillPrompt}}',`content`)>0
    AND LOCATE('{{fieldDefinitions}}',`content`)>0
    AND LOCATE('{{currentDraft}}',`content`)>0
    AND LOCATE('{{formatGuidance}}',`content`)>0
    AND LOCATE('{{documentEvidence}}',`content`)>0
);

SET @industry_fund_context_repair = (
  SELECT COUNT(*)
  FROM `ai_prompt` p
  JOIN `ai_prompt_version` v
    ON v.`prompt_id`=p.`id` AND v.`version`=p.`active_version`
  WHERE p.`id`=@industry_fund_prompt_id
    AND @industry_fund_context_source_version IS NOT NULL
    AND (
      LOCATE('{{agentSystemPrompt}}',v.`content`)=0
      OR LOCATE('{{skillPrompt}}',v.`content`)=0
      OR LOCATE('{{fieldDefinitions}}',v.`content`)=0
      OR LOCATE('{{currentDraft}}',v.`content`)=0
      OR LOCATE('{{formatGuidance}}',v.`content`)=0
      OR LOCATE('{{documentEvidence}}',v.`content`)=0
    )
);

SET @industry_fund_context_version = (
  SELECT COALESCE(`latest_version`,0) + 1
  FROM `ai_prompt`
  WHERE `id`=@industry_fund_prompt_id
);

START TRANSACTION;

UPDATE `ai_prompt_version`
SET `status`='ARCHIVED'
WHERE @industry_fund_context_repair>0
  AND `prompt_id`=@industry_fund_prompt_id
  AND `status`='PUBLISHED';

INSERT INTO `ai_prompt_version`
(`prompt_id`,`version`,`content`,`variables_json`,`change_log`,`status`,`checksum`,`publish_time`,`create_dept`,`create_by`,`create_time`)
SELECT source.`prompt_id`,@industry_fund_context_version,source.`content`,source.`variables_json`,
  '恢复智能填单运行上下文占位符，修复识别无结果',
  'PUBLISHED',source.`checksum`,NOW(),103,1,NOW()
FROM `ai_prompt_version` source
WHERE @industry_fund_context_repair>0
  AND source.`prompt_id`=@industry_fund_prompt_id
  AND source.`version`=@industry_fund_context_source_version;

UPDATE `ai_prompt`
SET `status`='PUBLISHED',
    `active_version`=@industry_fund_context_version,
    `latest_version`=@industry_fund_context_version
WHERE @industry_fund_context_repair>0
  AND `id`=@industry_fund_prompt_id;

COMMIT;
