package org.ruoyi.service.vector.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.ruoyi.domain.bo.vector.QueryVectorBo;
import org.ruoyi.domain.bo.vector.StoreEmbeddingBo;
import org.ruoyi.domain.vo.knowledge.KnowledgeRetrievalVo;
import org.ruoyi.factory.VectorStoreStrategyFactory;
import org.ruoyi.mapper.knowledge.KnowledgeInfoMapper;
import org.ruoyi.domain.entity.knowledge.KnowledgeInfo;
import org.ruoyi.service.vector.VectorStoreService;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.HashSet;
import java.util.Set;

/**
 * 向量库管理
 *
 * @author ageer
 */
@Service
@Primary
@Slf4j
@RequiredArgsConstructor
public class VectorStoreServiceImpl implements VectorStoreService {

    private final VectorStoreStrategyFactory strategyFactory;
    private final KnowledgeInfoMapper knowledgeInfoMapper;


    /**
     * 获取当前配置的向量库策略
     */
    private VectorStoreService getCurrentStrategy() {
        return strategyFactory.getStrategy();
    }

    private VectorStoreService getStrategy(String type) {
        return strategyFactory.getStrategy(type);
    }

    private String vectorTypeForKid(String kid) {
        try {
            KnowledgeInfo info = knowledgeInfoMapper.selectById(Long.parseLong(kid));
            return info == null ? null : info.getVectorModel();
        } catch (Exception e) {
            log.warn("无法解析知识库向量类型, kid={}", kid, e);
            return null;
        }
    }

    @Override
    public void createSchema(String kid, String modelName) {
        VectorStoreService strategy = getStrategy(vectorTypeForKid(kid));
        strategy.createSchema(kid, modelName);
    }

    @Override
    public void storeEmbeddings(StoreEmbeddingBo storeEmbeddingBo) {
        log.info("存储向量数据: kid={}, docId={}, 数据条数={}",
                storeEmbeddingBo.getKid(), storeEmbeddingBo.getDocId(), storeEmbeddingBo.getChunkList().size());
        VectorStoreService strategy = getStrategy(storeEmbeddingBo.getVectorStoreName());
        strategy.storeEmbeddings(storeEmbeddingBo);
    }

    @Override
    public List<String> getQueryVector(QueryVectorBo queryVectorBo) {
        log.info("查询向量数据: kid={}, query={}, maxResults={}",
                queryVectorBo.getKid(), queryVectorBo.getQuery(), queryVectorBo.getMaxResults());
        VectorStoreService strategy = getStrategy(queryVectorBo.getVectorModelName());
        return strategy.getQueryVector(queryVectorBo);
    }

    @Override
    public List<KnowledgeRetrievalVo> search(QueryVectorBo queryVectorBo) {
        log.info("执行向量搜索: kid={}, query={}, allowedDocCount={}", queryVectorBo.getKid(), queryVectorBo.getQuery(),
            queryVectorBo.getAllowedDocIds() == null ? "ALL" : queryVectorBo.getAllowedDocIds().size());
        VectorStoreService strategy = getStrategy(queryVectorBo.getVectorModelName());
        Integer requested = queryVectorBo.getMaxResults();
        if (queryVectorBo.getAllowedDocIds() != null && !queryVectorBo.getAllowedDocIds().isEmpty()) {
            queryVectorBo.setMaxResults(Math.max(requested == null ? 10 : requested,
                Math.min(200, queryVectorBo.getAllowedDocIds().size() * 20)));
        }
        List<KnowledgeRetrievalVo> results = strategy.search(queryVectorBo);
        queryVectorBo.setMaxResults(requested);
        if (queryVectorBo.getAllowedDocIds() == null) return results;
        if (queryVectorBo.getAllowedDocIds().isEmpty()) return List.of();
        Set<String> allowed = new HashSet<>(queryVectorBo.getAllowedDocIds());
        int limit = requested == null ? 10 : requested;
        return results.stream().filter(item -> allowed.contains(item.getDocId())).limit(limit).toList();
    }

    @Override
    public void removeById(String id, String modelName) {
        log.info("根据ID删除向量数据: id={}, modelName={}", id, modelName);
        VectorStoreService strategy = getStrategy(modelName);
        strategy.removeById(id, modelName);
    }

    @Override
    public void removeByDocId(String docId, String kid) {
        log.info("根据docId删除向量数据: docId={}, kid={}", docId, kid);
        VectorStoreService strategy = getStrategy(vectorTypeForKid(kid));
        strategy.removeByDocId(docId, kid);
    }

    @Override
    public void removeByFid(String fid, String kid) {
        log.info("根据fid删除向量数据: fid={}, kid={}", fid, kid);
        VectorStoreService strategy = getStrategy(vectorTypeForKid(kid));
        strategy.removeByFid(fid, kid);
    }
}
