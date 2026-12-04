package org.ruoyi.service.financialreport;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.ruoyi.common.chat.domain.vo.chat.ChatModelVo;
import org.ruoyi.common.chat.service.chat.IChatModelService;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.core.utils.StringUtils;
import org.ruoyi.config.FinancialReportAgentProperties;
import org.ruoyi.domain.bo.knowledge.KnowledgeInfoBo;
import org.ruoyi.domain.bo.vector.QueryVectorBo;
import org.ruoyi.domain.vo.knowledge.KnowledgeInfoVo;
import org.ruoyi.domain.vo.knowledge.KnowledgeRetrievalVo;
import org.ruoyi.service.knowledge.IKnowledgeInfoService;
import org.ruoyi.service.retrieval.KnowledgeRetrievalService;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 将 RuoYi 知识库中的财报分析方法论注入财报智能体提示词。
 *
 * <p>知识库只提供指标口径、分析框架和风险规则，不允许覆盖上传财报中的
 * 事实、数字和页码证据。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FinancialReportKnowledgeBinder {

    private static final String DEFAULT_RETRIEVAL_QUERY =
        "产业基金 GP 企业财报分析方法 财务指标计算 盈利能力 资产运营效率 现金流质量 "
            + "偿债能力 ROE 主营业务 行业竞争力 竞争壁垒 成长性 投资价值 产业协同 "
            + "投后价值创造 退出约束 风险分级 ST 风险 投资判断 数据质量";

    private final FinancialReportAgentProperties properties;
    private final IKnowledgeInfoService knowledgeInfoService;
    private final IChatModelService chatModelService;
    private final KnowledgeRetrievalService knowledgeRetrievalService;

    public BindingResult bind(List<ChatMessage> messages, String instruction, String fileName) {
        if (!properties.isKnowledgeEnabled()) {
            return BindingResult.disabled();
        }
        try {
            KnowledgeInfoVo knowledge = resolveKnowledge();
            if (knowledge == null) {
                return unavailable("未找到绑定知识库");
            }
            ChatModelVo embeddingModel = chatModelService.selectModelByName(knowledge.getEmbeddingModel());
            if (embeddingModel == null) {
                return unavailable("绑定知识库的向量模型不存在: " + knowledge.getEmbeddingModel());
            }

            QueryVectorBo query = buildQuery(knowledge, embeddingModel, instruction, fileName);
            List<KnowledgeRetrievalVo> hits = knowledgeRetrievalService.retrieve(query);
            if (hits == null || hits.isEmpty()) {
                return unavailable("绑定知识库未召回可用内容");
            }

            String context = buildContext(knowledge, hits);
            int insertIndex = messages.isEmpty() ? 0 : 1;
            messages.add(insertIndex, SystemMessage.from(context));
            log.info("[FINANCIAL_REPORT_KNOWLEDGE] stage=BOUND knowledgeId={} name={} hitCount={} contextChars={}",
                knowledge.getId(), knowledge.getName(), hits.size(), context.length());
            return BindingResult.bound(knowledge, hits.size(), context.length());
        } catch (Exception error) {
            if (error instanceof ServiceException serviceException && properties.isKnowledgeRequired()) {
                throw serviceException;
            }
            if (properties.isKnowledgeRequired()) {
                throw new ServiceException("财报分析知识库绑定失败：" + rootMessage(error));
            }
            log.warn("财报分析知识库增强不可用，继续使用 Agent Skill, error={}", rootMessage(error));
            return BindingResult.unavailable(rootMessage(error));
        }
    }

    private KnowledgeInfoVo resolveKnowledge() {
        if (properties.getKnowledgeId() != null) {
            return knowledgeInfoService.queryById(properties.getKnowledgeId());
        }
        String configuredName = StringUtils.trim(properties.getKnowledgeName());
        if (StringUtils.isBlank(configuredName)) {
            throw new ServiceException("未配置财报分析知识库 ID 或名称");
        }
        KnowledgeInfoBo query = new KnowledgeInfoBo();
        query.setName(configuredName);
        return knowledgeInfoService.queryList(query).stream()
            .filter(item -> configuredName.equals(item.getName()))
            .findFirst()
            .orElse(null);
    }

    private QueryVectorBo buildQuery(
        KnowledgeInfoVo knowledge,
        ChatModelVo embeddingModel,
        String instruction,
        String fileName
    ) {
        QueryVectorBo query = new QueryVectorBo();
        String userContext = String.join(" ",
            StringUtils.defaultString(fileName), StringUtils.defaultString(instruction)).trim();
        query.setQuery(DEFAULT_RETRIEVAL_QUERY + (userContext.isEmpty() ? "" : " " + userContext));
        query.setKid(String.valueOf(knowledge.getId()));
        query.setApiKey(embeddingModel.getApiKey());
        query.setBaseUrl(embeddingModel.getApiHost());
        query.setEmbeddingModelName(knowledge.getEmbeddingModel());
        query.setVectorModelName(knowledge.getVectorModel());
        int configuredLimit = Math.max(1, properties.getKnowledgeMaxResults());
        int knowledgeLimit = knowledge.getRetrieveLimit() == null ? configuredLimit : knowledge.getRetrieveLimit();
        query.setMaxResults(Math.min(configuredLimit, Math.max(1, knowledgeLimit)));
        query.setSimilarityThreshold(knowledge.getSimilarityThreshold());
        query.setEnableHybrid(Objects.equals(knowledge.getEnableHybrid(), 1));
        query.setHybridAlpha(knowledge.getHybridAlpha());
        query.setEnableRerank(Objects.equals(knowledge.getEnableRerank(), 1));
        query.setRerankModelName(knowledge.getRerankModel());
        query.setRerankTopN(knowledge.getRerankTopN());
        query.setRerankScoreThreshold(knowledge.getRerankScoreThreshold());
        return query;
    }

    private String buildContext(KnowledgeInfoVo knowledge, List<KnowledgeRetrievalVo> hits) {
        int maxChars = Math.max(1_000, properties.getKnowledgeMaxContextChars());
        StringBuilder context = new StringBuilder(Math.min(maxChars, 10_000));
        context.append("以下内容来自当前财报智能体绑定的专业知识库《")
            .append(knowledge.getName())
            .append("》。仅用于分析口径、计算方法、风险框架和报告结构指导；")
            .append("不得把知识库示例数据当作本次公司的真实数据，不得覆盖上传财报中的事实、页码或单位。")
            .append("知识库与上传财报冲突时，以上传财报证据为准。\n\n");
        int appended = 0;
        for (KnowledgeRetrievalVo hit : hits) {
            String content = StringUtils.trim(hit.getContent());
            if (StringUtils.isBlank(content)) {
                continue;
            }
            String header = "[知识库片段" + (appended + 1) + " | 来源: "
                + StringUtils.defaultIfBlank(hit.getSourceName(), "未知来源") + "]\n";
            int remaining = maxChars - context.length() - header.length() - 2;
            if (remaining <= 0) {
                break;
            }
            context.append(header)
                .append(StringUtils.substring(content, 0, remaining))
                .append("\n\n");
            appended++;
        }
        if (appended == 0) {
            throw new ServiceException("绑定知识库召回内容为空");
        }
        return context.toString().trim();
    }

    private BindingResult unavailable(String message) {
        if (properties.isKnowledgeRequired()) {
            throw new ServiceException("财报分析知识库不可用：" + message);
        }
        log.warn("财报分析知识库增强不可用，继续使用 Agent Skill, error={}", message);
        return BindingResult.unavailable(message);
    }

    private static String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return StringUtils.defaultIfBlank(current.getMessage(), current.getClass().getSimpleName());
    }

    public record BindingResult(
        boolean enabled,
        boolean bound,
        Long knowledgeId,
        String knowledgeName,
        int hitCount,
        int contextChars,
        String message
    ) {
        static BindingResult disabled() {
            return new BindingResult(false, false, null, null, 0, 0, "知识库增强已关闭");
        }

        static BindingResult unavailable(String message) {
            return new BindingResult(true, false, null, null, 0, 0, message);
        }

        static BindingResult bound(KnowledgeInfoVo knowledge, int hitCount, int contextChars) {
            return new BindingResult(true, true, knowledge.getId(), knowledge.getName(), hitCount, contextChars, "已绑定");
        }

        public Map<String, Object> toMetadata() {
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("enabled", enabled);
            metadata.put("bound", bound);
            if (knowledgeId != null) {
                metadata.put("knowledge_id", String.valueOf(knowledgeId));
            }
            if (StringUtils.isNotBlank(knowledgeName)) {
                metadata.put("knowledge_name", knowledgeName);
            }
            metadata.put("hit_count", hitCount);
            metadata.put("context_chars", contextChars);
            metadata.put("message", message);
            return metadata;
        }
    }
}
