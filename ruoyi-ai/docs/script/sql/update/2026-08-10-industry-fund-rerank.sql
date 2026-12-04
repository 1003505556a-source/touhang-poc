-- 产业基金智能填单：强制启用 RAG 重排序。可重复执行。
-- qwen3-rerank 必须对应“模型管理”中已启用的重排序模型名称；如使用其他模型，请修改参数值。
INSERT INTO `sys_config`
(`config_id`, `tenant_id`, `config_name`, `config_key`, `config_value`, `config_type`,
 `create_dept`, `create_by`, `create_time`, `update_by`, `update_time`, `remark`)
SELECT 19014, '000000', '产业基金-重排序模型', 'industry.fund.rerankModel', 'qwen3-rerank', 'N',
       103, 1, NOW(), NULL, NULL, '产业基金RAG强制使用的重排序模型名称'
WHERE NOT EXISTS (
    SELECT 1 FROM `sys_config`
    WHERE `tenant_id` = '000000' AND `config_key` = 'industry.fund.rerankModel'
);

-- 同步已有的产业基金共享知识库；新建知识库由应用代码自动开启。
UPDATE `knowledge_info` knowledge
INNER JOIN `industry_fund_shared_knowledge` binding
        ON binding.`knowledge_id` = knowledge.`id`
       AND binding.`tenant_id` = knowledge.`tenant_id`
SET knowledge.`enable_rerank` = 1,
    knowledge.`rerank_model` = 'qwen3-rerank',
    knowledge.`rerank_top_n` = 6,
    knowledge.`rerank_score_threshold` = 0,
    knowledge.`update_time` = NOW();
