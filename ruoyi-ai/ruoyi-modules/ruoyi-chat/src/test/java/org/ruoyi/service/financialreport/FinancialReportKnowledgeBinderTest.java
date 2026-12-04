package org.ruoyi.service.financialreport;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.ruoyi.common.chat.domain.vo.chat.ChatModelVo;
import org.ruoyi.common.chat.service.chat.IChatModelService;
import org.ruoyi.config.FinancialReportAgentProperties;
import org.ruoyi.domain.bo.knowledge.KnowledgeInfoBo;
import org.ruoyi.domain.bo.vector.QueryVectorBo;
import org.ruoyi.domain.vo.knowledge.KnowledgeInfoVo;
import org.ruoyi.domain.vo.knowledge.KnowledgeRetrievalVo;
import org.ruoyi.service.knowledge.IKnowledgeInfoService;
import org.ruoyi.service.retrieval.KnowledgeRetrievalService;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("dev")
class FinancialReportKnowledgeBinderTest {

    @Test
    void bindsConfiguredKnowledgeAsMethodologySystemMessage() {
        FinancialReportAgentProperties properties = new FinancialReportAgentProperties();
        // 旧绑定器仅保留兼容测试；生产财报分析网关不再调用该入口。
        properties.setKnowledgeEnabled(true);
        properties.setKnowledgeName("财报分析");
        properties.setKnowledgeMaxResults(6);
        properties.setKnowledgeMaxContextChars(9_000);

        IKnowledgeInfoService knowledgeInfoService = mock(IKnowledgeInfoService.class);
        IChatModelService chatModelService = mock(IChatModelService.class);
        KnowledgeRetrievalService retrievalService = mock(KnowledgeRetrievalService.class);

        KnowledgeInfoVo knowledge = new KnowledgeInfoVo();
        knowledge.setId(2087498741938737153L);
        knowledge.setName("财报分析");
        knowledge.setEmbeddingModel("embedding-3");
        knowledge.setVectorModel("milvus");
        knowledge.setRetrieveLimit(10);
        knowledge.setSimilarityThreshold(0.5);
        knowledge.setEnableHybrid(0);
        knowledge.setEnableRerank(0);
        when(knowledgeInfoService.queryList(any(KnowledgeInfoBo.class))).thenReturn(List.of(knowledge));

        ChatModelVo embeddingModel = new ChatModelVo();
        embeddingModel.setModelName("embedding-3");
        embeddingModel.setApiKey("id.secret");
        embeddingModel.setApiHost("https://open.bigmodel.cn");
        when(chatModelService.selectModelByName("embedding-3")).thenReturn(embeddingModel);
        when(retrievalService.retrieve(any(QueryVectorBo.class))).thenReturn(List.of(
            KnowledgeRetrievalVo.builder()
                .content("ROE 应拆解净利率、资产周转率和权益乘数。")
                .sourceName("企业财报分析知识库.md")
                .score(0.88)
                .build()
        ));

        FinancialReportKnowledgeBinder binder = new FinancialReportKnowledgeBinder(
            properties, knowledgeInfoService, chatModelService, retrievalService
        );
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(SystemMessage.from("Agent Skill"));
        messages.add(UserMessage.from("上传财报证据"));

        FinancialReportKnowledgeBinder.BindingResult result = binder.bind(
            messages, "重点分析盈利能力", "某公司2025年年度报告.pdf"
        );

        assertTrue(result.bound());
        assertEquals(2087498741938737153L, result.knowledgeId());
        assertEquals(1, result.hitCount());
        assertEquals(3, messages.size());
        String injected = ((SystemMessage) messages.get(1)).text();
        assertTrue(injected.contains("知识库《财报分析》"));
        assertTrue(injected.contains("不得把知识库示例数据当作本次公司的真实数据"));
        assertTrue(injected.contains("ROE 应拆解"));

        ArgumentCaptor<QueryVectorBo> queryCaptor = ArgumentCaptor.forClass(QueryVectorBo.class);
        verify(retrievalService).retrieve(queryCaptor.capture());
        QueryVectorBo query = queryCaptor.getValue();
        assertEquals("2087498741938737153", query.getKid());
        assertEquals("embedding-3", query.getEmbeddingModelName());
        assertEquals("milvus", query.getVectorModelName());
        assertEquals(6, query.getMaxResults());
        assertTrue(query.getQuery().contains("某公司2025年年度报告.pdf"));
        assertTrue(query.getQuery().contains("重点分析盈利能力"));
        assertTrue(query.getQuery().contains("主营业务"));
        assertTrue(query.getQuery().contains("行业竞争力"));
        assertTrue(query.getQuery().contains("产业协同"));
        assertTrue(query.getQuery().contains("退出约束"));
    }
}
