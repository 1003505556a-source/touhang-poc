package org.ruoyi.service.knowledge.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.crypto.digest.DigestUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.ruoyi.common.chat.domain.vo.chat.ChatModelVo;
import org.ruoyi.common.chat.service.chat.IChatModelService;
import org.ruoyi.enums.KnowledgeAttachStatus;
import org.ruoyi.common.core.domain.dto.OssDTO;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.core.service.OssService;
import org.ruoyi.common.core.utils.MapstructUtils;
import org.ruoyi.common.core.utils.SpringUtils;
import org.ruoyi.common.core.utils.StringUtils;
import org.ruoyi.common.mybatis.core.page.PageQuery;
import org.ruoyi.common.mybatis.core.page.TableDataInfo;
import org.ruoyi.domain.bo.knowledge.KnowledgeAttachBo;
import org.ruoyi.domain.bo.knowledge.KnowledgeInfoUploadBo;
import org.ruoyi.domain.bo.vector.StoreEmbeddingBo;
import org.ruoyi.domain.entity.knowledge.KnowledgeAttach;
import org.ruoyi.domain.entity.knowledge.KnowledgeFragment;
import org.ruoyi.domain.vo.knowledge.DocFragmentCountVo;
import org.ruoyi.domain.vo.knowledge.KnowledgeAttachVo;
import org.ruoyi.domain.vo.knowledge.KnowledgeInfoVo;
import org.ruoyi.domain.vo.knowledge.KnowledgeReparseVo;
import org.ruoyi.factory.ResourceLoaderFactory;
import org.ruoyi.mapper.knowledge.KnowledgeAttachMapper;
import org.ruoyi.mapper.knowledge.KnowledgeFragmentMapper;
import org.ruoyi.service.knowledge.IKnowledgeAttachService;
import org.ruoyi.service.knowledge.IKnowledgeInfoService;
import org.ruoyi.service.knowledge.ResourceLoader;
import org.ruoyi.service.knowledge.DocumentSplitConfig;
import org.ruoyi.service.vector.VectorStoreService;
import org.ruoyi.service.retrieval.KnowledgeRetrievalService;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.io.ByteArrayInputStream;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 知识库附件Service业务层处理
 *
 * @author ageerle
 * @date 2025-12-17
 */
@Slf4j
@RequiredArgsConstructor
@Service
public class KnowledgeAttachServiceImpl implements IKnowledgeAttachService {

    private final KnowledgeAttachMapper baseMapper;
    private final IKnowledgeInfoService knowledgeInfoService;
    private final KnowledgeFragmentMapper knowledgeFragmentMapper;
    private final IChatModelService chatModelService;
    private final ResourceLoaderFactory resourceLoaderFactory;
    private final VectorStoreService vectorStoreService;
    private final OssService ossService;
    private final KnowledgeRetrievalService knowledgeRetrievalService;

    @Override
    public KnowledgeAttachVo queryById(Long id) {
        return baseMapper.selectVoById(id);
    }

    @Override
    public TableDataInfo<KnowledgeAttachVo> queryPageList(KnowledgeAttachBo bo, PageQuery pageQuery) {
        LambdaQueryWrapper<KnowledgeAttach> lqw = buildQueryWrapper(bo);
        Page<KnowledgeAttachVo> result = baseMapper.selectVoPage(pageQuery.build(), lqw);
        fillFragmentCount(result.getRecords());
        return TableDataInfo.build(result);
    }

    @Override
    public List<KnowledgeAttachVo> queryList(KnowledgeAttachBo bo) {
        LambdaQueryWrapper<KnowledgeAttach> lqw = buildQueryWrapper(bo);
        List<KnowledgeAttachVo> list = baseMapper.selectVoList(lqw);
        fillFragmentCount(list);
        return list;
    }

    private void fillFragmentCount(List<KnowledgeAttachVo> records) {
        if (records == null || records.isEmpty()) return;
        List<String> docIds = records.stream()
            .map(KnowledgeAttachVo::getDocId)
            .filter(StringUtils::isNotBlank)
            .distinct()
            .collect(Collectors.toList());
        if (docIds.isEmpty()) return;
        List<DocFragmentCountVo> countList = knowledgeFragmentMapper.selectFragmentCountByDocIds(docIds);
        Map<String, Integer> countMap = countList.stream()
            .collect(Collectors.toMap(DocFragmentCountVo::getDocId, DocFragmentCountVo::getFragmentCount, (k1, k2) -> k1));
        for (KnowledgeAttachVo vo : records) {
            vo.setFragmentCount(countMap.getOrDefault(vo.getDocId(), 0));
        }
    }

    private LambdaQueryWrapper<KnowledgeAttach> buildQueryWrapper(KnowledgeAttachBo bo) {
        LambdaQueryWrapper<KnowledgeAttach> lqw = Wrappers.lambdaQuery();
        lqw.orderByAsc(KnowledgeAttach::getId);
        lqw.eq(bo.getKnowledgeId() != null, KnowledgeAttach::getKnowledgeId, bo.getKnowledgeId());
        lqw.like(StringUtils.isNotBlank(bo.getName()), KnowledgeAttach::getName, bo.getName());
        lqw.eq(StringUtils.isNotBlank(bo.getType()), KnowledgeAttach::getType, bo.getType());
        lqw.eq(bo.getOssId() != null, KnowledgeAttach::getOssId, bo.getOssId());
        return lqw;
    }

    @Override
    public Boolean insertByBo(KnowledgeAttachBo bo) {
        KnowledgeAttach add = MapstructUtils.convert(bo, KnowledgeAttach.class);
        boolean flag = baseMapper.insert(add) > 0;
        if (flag) {
            bo.setId(add.getId());
        }
        return flag;
    }

    @Override
    public Boolean updateByBo(KnowledgeAttachBo bo) {
        KnowledgeAttach update = MapstructUtils.convert(bo, KnowledgeAttach.class);
        return baseMapper.updateById(update) > 0;
    }

    @Override
    public Boolean deleteWithValidByIds(Collection<Long> ids, Boolean isValid) {
        // 删除附件前，同步清理其片段记录与向量库中的向量
        List<KnowledgeAttach> attaches = baseMapper.selectByIds(ids);
        for (KnowledgeAttach attach : attaches) {
            String docId = attach.getDocId();
            String kid = String.valueOf(attach.getKnowledgeId());
            vectorStoreService.removeByDocId(docId, kid);
            knowledgeFragmentMapper.delete(
                Wrappers.<KnowledgeFragment>lambdaQuery().eq(KnowledgeFragment::getDocId, docId));
            if (attach.getOssId() != null) {
                ossService.deleteFile(attach.getOssId());
            }
            knowledgeRetrievalService.invalidateKnowledge(kid);
        }
        return baseMapper.deleteByIds(ids) > 0;
    }

    @Override
    public void upload(KnowledgeInfoUploadBo bo) {
        MultipartFile file = bo.getFile();
        final String fileHash;
        try (InputStream input = file.getInputStream()) {
            fileHash = DigestUtil.sha256Hex(input);
        } catch (Exception e) {
            throw new ServiceException("计算文件摘要失败", e);
        }
        boolean duplicate = baseMapper.exists(Wrappers.<KnowledgeAttach>lambdaQuery()
            .eq(KnowledgeAttach::getKnowledgeId, bo.getKnowledgeId())
            .eq(KnowledgeAttach::getFileHash, fileHash));
        if (duplicate) {
            throw new ServiceException("该文件已上传，请勿重复提交");
        }
        OssDTO ossDTO = ossService.uploadFile(file);

        KnowledgeAttach knowledgeAttach = new KnowledgeAttach();
        knowledgeAttach.setKnowledgeId(bo.getKnowledgeId());
        knowledgeAttach.setOssId(ossDTO.getOssId());
        knowledgeAttach.setDocId(RandomUtil.randomString(10));
        knowledgeAttach.setFileHash(fileHash);
        knowledgeAttach.setName(ossDTO.getOriginalName());
        knowledgeAttach.setType(ossDTO.getFileSuffix());
        knowledgeAttach.setStatus(KnowledgeAttachStatus.WAITING.getCode()); // 待解析

        baseMapper.insert(knowledgeAttach);

        if (Boolean.TRUE.equals(bo.getAutoParse())) {
            // 通过 SpringUtils 获取代理对象，确保 @Async 生效
            SpringUtils.getBean(IKnowledgeAttachService.class).parse(knowledgeAttach.getId());
        }
    }

    @Override
    public Long attachExistingOss(Long knowledgeId, Long ossId, boolean autoParse) {
        List<OssDTO> files = ossService.selectByIds(String.valueOf(ossId));
        if (files == null || files.isEmpty()) {
            throw new ServiceException("OSS文件不存在或无权访问");
        }
        final String fileHash;
        try {
            fileHash = DigestUtil.sha256Hex(ossService.downloadBytes(ossId));
        } catch (Exception error) {
            throw new ServiceException("计算文件摘要失败", error);
        }
        KnowledgeAttach existing = baseMapper.selectOne(Wrappers.<KnowledgeAttach>lambdaQuery()
            .eq(KnowledgeAttach::getKnowledgeId, knowledgeId)
            .eq(KnowledgeAttach::getFileHash, fileHash)
            .last("limit 1"));
        if (existing != null) {
            if (autoParse && !KnowledgeAttachStatus.COMPLETED.getCode().equals(existing.getStatus())) {
                scheduleParseAfterCommit(existing.getId());
            }
            return existing.getId();
        }

        OssDTO file = files.get(0);
        KnowledgeAttach attach = new KnowledgeAttach();
        attach.setKnowledgeId(knowledgeId);
        attach.setOssId(ossId);
        attach.setDocId(RandomUtil.randomString(10));
        attach.setFileHash(fileHash);
        attach.setName(StringUtils.defaultIfBlank(file.getOriginalName(), file.getFileName()));
        attach.setType(StringUtils.removeStart(file.getFileSuffix(), "."));
        attach.setStatus(KnowledgeAttachStatus.WAITING.getCode());
        baseMapper.insert(attach);
        if (autoParse) {
            scheduleParseAfterCommit(attach.getId());
        }
        return attach.getId();
    }

    /**
     * 异步解析必须在当前事务提交后启动，否则解析线程可能查不到刚插入的附件，
     * 将任务永久遗留在 WAITING 状态。
     */
    private void scheduleParseAfterCommit(Long attachId) {
        Runnable parseTask = () -> SpringUtils.getBean(IKnowledgeAttachService.class).parse(attachId);
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            parseTask.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                parseTask.run();
            }
        });
    }

    @Override
    public Long attachText(Long knowledgeId, String name, String content) {
        if (StringUtils.isBlank(content)) throw new ServiceException("知识文本不能为空");
        KnowledgeInfoVo info = knowledgeInfoService.queryById(knowledgeId);
        if (info == null) throw new ServiceException("知识库不存在: " + knowledgeId);
        String hash = DigestUtil.sha256Hex(content);
        KnowledgeAttach existing = baseMapper.selectOne(Wrappers.<KnowledgeAttach>lambdaQuery()
            .eq(KnowledgeAttach::getKnowledgeId, knowledgeId).eq(KnowledgeAttach::getFileHash, hash).last("limit 1"));
        if (existing != null) return existing.getId();

        KnowledgeAttach attach = new KnowledgeAttach();
        attach.setKnowledgeId(knowledgeId);
        attach.setDocId(RandomUtil.randomString(10));
        attach.setFileHash(hash);
        attach.setName(name);
        attach.setType("md");
        attach.setStatus(KnowledgeAttachStatus.PARSING.getCode());
        baseMapper.insert(attach);
        try {
            int blockSize = info.getTextBlockSize() == null ? 1000 : info.getTextBlockSize().intValue();
            int overlap = info.getOverlapChar() == null ? 100 : info.getOverlapChar().intValue();
            List<String> chunks = new ArrayList<>();
            for (int start = 0; start < content.length();) {
                int end = Math.min(content.length(), start + blockSize);
                chunks.add(content.substring(start, end));
                if (end == content.length()) break;
                start = Math.max(start + 1, end - overlap);
            }
            List<String> fids = new ArrayList<>();
            List<KnowledgeFragment> fragments = new ArrayList<>();
            for (int i = 0; i < chunks.size(); i++) {
                String fid = RandomUtil.randomString(10);
                fids.add(fid);
                KnowledgeFragment fragment = new KnowledgeFragment();
                fragment.setKnowledgeId(knowledgeId); fragment.setDocId(attach.getDocId()); fragment.setFid(fid);
                fragment.setIdx(i); fragment.setContent(chunks.get(i)); fragment.setCreateTime(new Date());
                fragments.add(fragment);
            }
            ChatModelVo model = chatModelService.selectModelByName(info.getEmbeddingModel());
            if (model == null) throw new ServiceException("知识库嵌入模型不存在: " + info.getEmbeddingModel());
            StoreEmbeddingBo store = new StoreEmbeddingBo();
            store.setKid(String.valueOf(knowledgeId)); store.setDocId(attach.getDocId()); store.setFids(fids);
            store.setChunkList(chunks); store.setVectorStoreName(info.getVectorModel());
            store.setEmbeddingModelName(info.getEmbeddingModel()); store.setApiKey(model.getApiKey()); store.setBaseUrl(model.getApiHost());
            vectorStoreService.storeEmbeddings(store);
            knowledgeFragmentMapper.insertBatch(fragments);
            attach.setStatus(KnowledgeAttachStatus.COMPLETED.getCode());
            attach.setRemark(null);
            baseMapper.updateById(attach);
            knowledgeRetrievalService.invalidateKnowledge(String.valueOf(knowledgeId));
            return attach.getId();
        } catch (Exception e) {
            attach.setStatus(KnowledgeAttachStatus.FAILED.getCode());
            attach.setRemark(StringUtils.substring(e.getMessage(), 0, 255));
            baseMapper.updateById(attach);
            throw e instanceof ServiceException se ? se : new ServiceException("格式经验向量化失败", e);
        }
    }

    @Async("knowledgeParseExecutor")
    @Override
    public void parse(Long id) {
        long pipelineStartedAt = System.currentTimeMillis();
        KnowledgeAttach attach = baseMapper.selectById(id);
        if (attach == null || KnowledgeAttachStatus.PARSING.getCode().equals(attach.getStatus())) {
            return;
        }

        int claimed = baseMapper.update(null, Wrappers.<KnowledgeAttach>lambdaUpdate()
            .set(KnowledgeAttach::getStatus, KnowledgeAttachStatus.PARSING.getCode())
            .set(KnowledgeAttach::getRemark, null)
            .eq(KnowledgeAttach::getId, id)
            .ne(KnowledgeAttach::getStatus, KnowledgeAttachStatus.PARSING.getCode()));
        if (claimed == 0) return;

        try {
            log.info("[KNOWLEDGE_INGEST_PIPELINE] stage=START attachId={} knowledgeId={} docId={} fileType={}",
                id, attach.getKnowledgeId(), attach.getDocId(), attach.getType());

            Long knowledgeId = attach.getKnowledgeId();
            String docId = attach.getDocId();
            KnowledgeInfoVo knowledgeInfoVo = knowledgeInfoService.queryById(knowledgeId);
            if (knowledgeInfoVo == null) {
                throw new ServiceException("知识库不存在: " + knowledgeId);
            }
            int blockSize = knowledgeInfoVo.getTextBlockSize() == null
                ? DocumentSplitConfig.DEFAULT_BLOCK_SIZE : knowledgeInfoVo.getTextBlockSize().intValue();
            int overlap = knowledgeInfoVo.getOverlapChar() == null
                ? DocumentSplitConfig.DEFAULT_OVERLAP : knowledgeInfoVo.getOverlapChar().intValue();
            DocumentSplitConfig splitConfig = new DocumentSplitConfig(
                knowledgeInfoVo.getSeparator(), blockSize, overlap, attach.getType());

            // 获取文件信息并下载
            List<OssDTO> ossDTOs = ossService.selectByIds(String.valueOf(attach.getOssId()));
            if (ossDTOs == null || ossDTOs.isEmpty()) {
                throw new RuntimeException("未找到对应的 OSS 文件信息");
            }
            OssDTO ossDTO = ossDTOs.get(0);
            String content;
            ResourceLoader resourceLoader = resourceLoaderFactory.getLoaderByFileType(attach.getType());
            // Read through the authenticated OSS client. The persisted URL may
            // point to a private bucket and therefore cannot be opened directly.
            long downloadStartedAt = System.currentTimeMillis();
            byte[] fileBytes = ossService.downloadBytes(attach.getOssId());
            log.info("[KNOWLEDGE_INGEST_PIPELINE] stage=DOWNLOAD_END attachId={} knowledgeId={} docId={} bytes={} durationMs={}",
                id, knowledgeId, docId, fileBytes.length, System.currentTimeMillis() - downloadStartedAt);
            long extractStartedAt = System.currentTimeMillis();
            try (InputStream inputStream = new ByteArrayInputStream(fileBytes)) {
                content = resourceLoader.getContent(inputStream);
            }
            log.info("[KNOWLEDGE_INGEST_PIPELINE] stage=CONTENT_EXTRACT_END attachId={} knowledgeId={} docId={} contentChars={} durationMs={}",
                id, knowledgeId, docId, content == null ? 0 : content.length(), System.currentTimeMillis() - extractStartedAt);
            long splitStartedAt = System.currentTimeMillis();
            List<String> chunkList = resourceLoader.getChunkList(content, splitConfig);

            if (CollUtil.isEmpty(chunkList)) {
                throw new RuntimeException("文档分片结果为空，请检查文档内容或分片器是否支持该文件类型");
            }
            log.info("[KNOWLEDGE_INGEST_PIPELINE] stage=CHUNK_END attachId={} knowledgeId={} docId={} chunkCount={} blockSize={} overlap={} durationMs={}",
                id, knowledgeId, docId, chunkList.size(), blockSize, overlap, System.currentTimeMillis() - splitStartedAt);

            // 重新解析前先清理旧的向量数据，避免向量重复累积
            List<String> fids = new ArrayList<>();
            List<KnowledgeFragment> knowledgeFragmentList = new ArrayList<>();
            for (int i = 0; i < chunkList.size(); i++) {
                String fid = RandomUtil.randomString(10);
                fids.add(fid);
                KnowledgeFragment knowledgeFragment = new KnowledgeFragment();
                knowledgeFragment.setKnowledgeId(knowledgeId);
                knowledgeFragment.setDocId(docId);
                knowledgeFragment.setFid(fid);
                knowledgeFragment.setIdx(i);
                knowledgeFragment.setContent(chunkList.get(i));
                knowledgeFragment.setCreateTime(new Date());
                knowledgeFragmentList.add(knowledgeFragment);
            }
            ChatModelVo chatModelVo = chatModelService.selectModelByName(knowledgeInfoVo.getEmbeddingModel());

            StoreEmbeddingBo storeEmbeddingBo = new StoreEmbeddingBo();
            storeEmbeddingBo.setKid(String.valueOf(knowledgeId));
            storeEmbeddingBo.setDocId(docId);
            storeEmbeddingBo.setFids(fids);
            storeEmbeddingBo.setChunkList(chunkList);
            storeEmbeddingBo.setVectorStoreName(knowledgeInfoVo.getVectorModel());
            storeEmbeddingBo.setEmbeddingModelName(knowledgeInfoVo.getEmbeddingModel());
            storeEmbeddingBo.setApiKey(chatModelVo.getApiKey());
            storeEmbeddingBo.setBaseUrl(chatModelVo.getApiHost());
            long embeddingStartedAt = System.currentTimeMillis();
            log.info("[KNOWLEDGE_INGEST_PIPELINE] stage=EMBEDDING_STORE_START attachId={} knowledgeId={} docId={} chunkCount={} embeddingModel={} vectorStore={}",
                id, knowledgeId, docId, chunkList.size(), knowledgeInfoVo.getEmbeddingModel(), knowledgeInfoVo.getVectorModel());
            try {
                // 写入新向量前，先按 docId 清理该文档的旧向量：
                // 历史数据的片段 fid 为迁移脚本回填的 MD5 值，与向量库中实际存储的 fid 不一致，
                // 按 fid 删除无法命中旧向量，会导致重复向量累积；按 docId 清理对三种向量库均一致有效。
                vectorStoreService.removeByDocId(docId, String.valueOf(knowledgeId));
                vectorStoreService.storeEmbeddings(storeEmbeddingBo);
                log.info("[KNOWLEDGE_INGEST_PIPELINE] stage=EMBEDDING_STORE_END attachId={} knowledgeId={} docId={} chunkCount={} durationMs={}",
                    id, knowledgeId, docId, chunkList.size(), System.currentTimeMillis() - embeddingStartedAt);
            } catch (Exception vectorError) {
                for (String newFid : fids) {
                    try {
                        vectorStoreService.removeByFid(newFid, String.valueOf(knowledgeId));
                    } catch (Exception cleanupError) {
                        log.error("补偿删除新向量失败, kid={}, fid={}", knowledgeId, newFid, cleanupError);
                    }
                }
                throw vectorError;
            }

            long fragmentStartedAt = System.currentTimeMillis();
            knowledgeFragmentMapper.delete(Wrappers.<KnowledgeFragment>lambdaQuery().eq(KnowledgeFragment::getDocId, docId));
            knowledgeFragmentMapper.insertBatch(knowledgeFragmentList);
            knowledgeRetrievalService.invalidateKnowledge(String.valueOf(knowledgeId));
            log.info("[KNOWLEDGE_INGEST_PIPELINE] stage=FRAGMENT_PERSIST_END attachId={} knowledgeId={} docId={} fragmentCount={} durationMs={}",
                id, knowledgeId, docId, knowledgeFragmentList.size(), System.currentTimeMillis() - fragmentStartedAt);

            // 使用显式更新，确保成功重试后旧错误能够被真正清空。
            // updateById 默认会忽略 null 字段，不能用于清除 remark。
            baseMapper.update(null, Wrappers.<KnowledgeAttach>lambdaUpdate()
                .set(KnowledgeAttach::getStatus, KnowledgeAttachStatus.COMPLETED.getCode())
                .set(KnowledgeAttach::getRemark, null)
                .eq(KnowledgeAttach::getId, id));
            log.info("[KNOWLEDGE_INGEST_PIPELINE] stage=COMPLETED attachId={} knowledgeId={} docId={} fragmentCount={} durationMs={}",
                id, knowledgeId, docId, knowledgeFragmentList.size(), System.currentTimeMillis() - pipelineStartedAt);
        } catch (Exception e) {
            log.error("[KNOWLEDGE_INGEST_PIPELINE] stage=FAILED attachId={} knowledgeId={} docId={} durationMs={} error={}",
                id, attach.getKnowledgeId(), attach.getDocId(), System.currentTimeMillis() - pipelineStartedAt, e.getMessage(), e);
            baseMapper.update(null, Wrappers.<KnowledgeAttach>lambdaUpdate()
                .set(KnowledgeAttach::getStatus, KnowledgeAttachStatus.FAILED.getCode())
                .set(KnowledgeAttach::getRemark, StringUtils.substring(e.getMessage(), 0, 255))
                .eq(KnowledgeAttach::getId, id));
        }
    }

    @Override
    public KnowledgeReparseVo reparseKnowledge(Long knowledgeId) {
        List<KnowledgeAttach> attachments = baseMapper.selectList(
            Wrappers.<KnowledgeAttach>lambdaQuery().eq(KnowledgeAttach::getKnowledgeId, knowledgeId));
        int submitted = 0;
        int skipped = 0;
        IKnowledgeAttachService proxy = SpringUtils.getBean(IKnowledgeAttachService.class);
        for (KnowledgeAttach attachment : attachments) {
            if (KnowledgeAttachStatus.PARSING.getCode().equals(attachment.getStatus())) {
                skipped++;
            } else {
                proxy.parse(attachment.getId());
                submitted++;
            }
        }
        return new KnowledgeReparseVo(submitted, skipped, attachments.size());
    }
}
