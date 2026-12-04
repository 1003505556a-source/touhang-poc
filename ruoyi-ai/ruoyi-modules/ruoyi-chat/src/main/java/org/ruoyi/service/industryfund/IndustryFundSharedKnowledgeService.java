package org.ruoyi.service.industryfund;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.core.service.ConfigService;
import org.ruoyi.common.core.utils.StringUtils;
import org.ruoyi.common.satoken.utils.LoginHelper;
import org.ruoyi.common.tenant.helper.TenantHelper;
import org.ruoyi.domain.bo.knowledge.KnowledgeInfoBo;
import org.ruoyi.domain.entity.industryfund.IndustryFundSharedKnowledge;
import org.ruoyi.mapper.industryfund.IndustryFundSharedKnowledgeMapper;
import org.ruoyi.service.knowledge.IKnowledgeInfoService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class IndustryFundSharedKnowledgeService {
    private final IndustryFundSharedKnowledgeMapper mapper;
    private final IKnowledgeInfoService knowledgeInfoService;
    private final ConfigService configService;

    public Long getOrCreate() {
        String tenantId = TenantHelper.getTenantId();
        IndustryFundSharedKnowledge binding = mapper.selectOne(Wrappers.<IndustryFundSharedKnowledge>lambdaQuery()
            .eq(IndustryFundSharedKnowledge::getTenantId, tenantId).last("limit 1"));
        if (binding != null && knowledgeInfoService.queryById(binding.getKnowledgeId()) != null) return binding.getKnowledgeId();

        String embeddingModel = configService.getConfigValue("industry.fund.embeddingModel");
        if (StringUtils.isBlank(embeddingModel)) {
            throw new ServiceException("请先在参数设置中配置 industry.fund.embeddingModel（已启用的嵌入模型名称）");
        }
        KnowledgeInfoBo bo = new KnowledgeInfoBo();
        bo.setUserId(LoginHelper.getUserId());
        bo.setName("产业基金智能填单共享知识库");
        bo.setDescription("租户内共享：当前填单事实材料与脱敏格式经验，检索时按文档范围隔离");
        bo.setShare(0L);
        bo.setOverlapChar(100L);
        bo.setRetrieveLimit(10L);
        bo.setSimilarityThreshold(0.55D);
        bo.setTextBlockSize(1000L);
        bo.setVectorModel(StringUtils.defaultIfBlank(configService.getConfigValue("industry.fund.vectorStore"), "milvus"));
        bo.setEmbeddingModel(embeddingModel);
        bo.setEnableHybrid(1);
        bo.setHybridAlpha(0.5D);
        bo.setEnableRerank(1);
        bo.setRerankModel(StringUtils.defaultIfBlank(
            configService.getConfigValue("industry.fund.rerankModel"), "qwen3-rerank"));
        bo.setRerankTopN(6);
        bo.setRerankScoreThreshold(0D);
        knowledgeInfoService.insertByBo(bo);

        IndustryFundSharedKnowledge created = new IndustryFundSharedKnowledge();
        created.setTenantId(tenantId);
        created.setKnowledgeId(bo.getId());
        try {
            mapper.insert(created);
            return bo.getId();
        } catch (DuplicateKeyException concurrentCreate) {
            // 另一个请求已创建绑定，丢弃本次空知识库并复用已有结果。
            knowledgeInfoService.deleteWithValidByIds(java.util.List.of(bo.getId()), true);
            IndustryFundSharedKnowledge winner = mapper.selectOne(Wrappers.<IndustryFundSharedKnowledge>lambdaQuery()
                .eq(IndustryFundSharedKnowledge::getTenantId, tenantId).last("limit 1"));
            if (winner == null) throw concurrentCreate;
            return winner.getKnowledgeId();
        }
    }

    public Long currentKnowledgeId() {
        IndustryFundSharedKnowledge binding = mapper.selectOne(Wrappers.<IndustryFundSharedKnowledge>lambdaQuery()
            .eq(IndustryFundSharedKnowledge::getTenantId, TenantHelper.getTenantId()).last("limit 1"));
        return binding == null ? null : binding.getKnowledgeId();
    }
}
