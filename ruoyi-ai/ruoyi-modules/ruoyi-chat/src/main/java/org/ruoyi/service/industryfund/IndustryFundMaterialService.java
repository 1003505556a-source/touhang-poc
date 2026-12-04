package org.ruoyi.service.industryfund;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.crypto.digest.DigestUtil;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.domain.dto.OssDTO;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.core.service.OssService;
import org.ruoyi.common.core.utils.StringUtils;
import org.ruoyi.common.tenant.helper.TenantHelper;
import org.ruoyi.domain.entity.industryfund.IndustryFundMaterial;
import org.ruoyi.domain.vo.industryfund.IndustryFundMaterialVo;
import org.ruoyi.mapper.industryfund.IndustryFundMaterialMapper;
import org.springframework.http.ContentDisposition;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

@Service
@RequiredArgsConstructor
public class IndustryFundMaterialService {
    private final IndustryFundDraftService draftService;
    private final IndustryFundMaterialMapper materialMapper;
    private final OssService ossService;
    private final IndustryFundMaterialParserService materialParserService;

    @Transactional(rollbackFor = Exception.class)
    public List<IndustryFundMaterialVo> bind(Long draftId, Collection<Long> ossIds) {
        draftService.requireDraft(draftId);
        String tenantId = TenantHelper.getTenantId();
        List<IndustryFundMaterialVo> result = new ArrayList<>();
        for (Long ossId : ossIds) {
            IndustryFundMaterial existing = materialMapper.selectOne(Wrappers.<IndustryFundMaterial>lambdaQuery()
                .eq(IndustryFundMaterial::getDraftId, draftId)
                .eq(IndustryFundMaterial::getOssId, ossId)
                .last("limit 1"));
            if (existing != null) {
                throw new ServiceException("该文件已在当前填单中上传，请勿重复提交");
            }
            OssDTO file = requireOss(ossId);
            String fileHash = sha256(ossId);
            upgradeLegacyHashes(draftId);
            boolean duplicate = materialMapper.exists(Wrappers.<IndustryFundMaterial>lambdaQuery()
                .eq(IndustryFundMaterial::getDraftId, draftId)
                .eq(IndustryFundMaterial::getFileHash, fileHash));
            if (duplicate) {
                throw new ServiceException("该文件已在当前填单中上传，请勿重复提交");
            }
            IndustryFundMaterial material = new IndustryFundMaterial();
            material.setDraftId(draftId);
            material.setOssId(ossId);
            material.setDocId(RandomUtil.randomString(10));
            material.setFileName(StringUtils.defaultIfBlank(file.getOriginalName(), file.getFileName()));
            material.setFileType(StringUtils.removeStart(file.getFileSuffix(), "."));
            material.setFileHash(fileHash);
            material.setParseStatus("WAITING");
            material.setParseProgress(0);
            try {
                materialMapper.insert(material);
            } catch (DuplicateKeyException duplicateKey) {
                throw new ServiceException("该文件已在当前填单中上传，请勿重复提交");
            }
            scheduleParseAfterCommit(material.getId(), tenantId);
            result.add(toVo(material));
        }
        return result;
    }

    private String sha256(Long ossId) {
        try {
            return DigestUtil.sha256Hex(ossService.downloadBytes(ossId));
        } catch (Exception error) {
            throw new ServiceException("计算文件摘要失败", error);
        }
    }

    /** 将优化前使用 oss ID 作为摘要的记录惰性升级为真实内容摘要。 */
    private void upgradeLegacyHashes(Long draftId) {
        List<IndustryFundMaterial> legacy = materialMapper.selectList(Wrappers.<IndustryFundMaterial>lambdaQuery()
            .eq(IndustryFundMaterial::getDraftId, draftId)
            .likeRight(IndustryFundMaterial::getFileHash, "oss:"));
        for (IndustryFundMaterial material : legacy) {
            String hash = sha256(material.getOssId());
            boolean hashAlreadyUsed = materialMapper.exists(Wrappers.<IndustryFundMaterial>lambdaQuery()
                .eq(IndustryFundMaterial::getDraftId, draftId)
                .eq(IndustryFundMaterial::getFileHash, hash)
                .ne(IndustryFundMaterial::getId, material.getId()));
            if (hashAlreadyUsed) continue;
            material.setFileHash(hash);
            materialMapper.updateById(material);
        }
    }

    public List<IndustryFundMaterialVo> list(Long draftId) {
        draftService.requireDraft(draftId);
        return materialMapper.selectList(Wrappers.<IndustryFundMaterial>lambdaQuery()
                .eq(IndustryFundMaterial::getDraftId, draftId)
                .orderByDesc(IndustryFundMaterial::getCreateTime))
            .stream().map(this::toVo).toList();
    }

    public void reparse(Long id) {
        IndustryFundMaterial material = requireMaterial(id);
        // 显式写入 null，避免 MyBatis-Plus 默认策略保留上一次失败原因。
        int updated = materialMapper.update(null, Wrappers.<IndustryFundMaterial>lambdaUpdate()
            .set(IndustryFundMaterial::getParseStatus, "WAITING")
            .set(IndustryFundMaterial::getParseProgress, 0)
            .set(IndustryFundMaterial::getParseError, null)
            .set(IndustryFundMaterial::getParsedContent, null)
            .eq(IndustryFundMaterial::getId, id)
            .ne(IndustryFundMaterial::getParseStatus, "PARSING"));
        if (updated == 0) {
            throw new ServiceException("材料正在解析，请稍后重试");
        }
        materialParserService.parseAsync(material.getId(), TenantHelper.getTenantId());
    }

    public void preview(Long id, HttpServletResponse response) throws IOException {
        IndustryFundMaterial material = requireMaterial(id);
        byte[] content = ossService.downloadBytes(material.getOssId());
        response.setContentType(MediaTypeFactory.getMediaType(material.getFileName())
            .orElse(MediaType.APPLICATION_OCTET_STREAM).toString());
        response.setContentLengthLong(content.length);
        response.setHeader("Content-Disposition", ContentDisposition.inline()
            .filename(material.getFileName(), StandardCharsets.UTF_8)
            .build().toString());
        response.getOutputStream().write(content);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        requireMaterial(id);
        materialMapper.deleteById(id);
    }

    private void scheduleParseAfterCommit(Long materialId, String tenantId) {
        Runnable parseTask = () -> materialParserService.parseAsync(materialId, tenantId);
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

    private IndustryFundMaterialVo toVo(IndustryFundMaterial material) {
        IndustryFundMaterialVo vo = new IndustryFundMaterialVo();
        vo.setId(material.getId());
        vo.setDraftId(material.getDraftId());
        vo.setOssId(material.getOssId());
        vo.setKnowledgeId(material.getKnowledgeId());
        vo.setKnowledgeAttachId(material.getKnowledgeAttachId());
        vo.setDocId(material.getDocId());
        vo.setFileName(material.getFileName());
        vo.setFileType(material.getFileType());
        vo.setFileSize(material.getFileSize());
        vo.setParseStatus(material.getParseStatus());
        vo.setParseProgress(material.getParseProgress());
        vo.setParseError(material.getParseError());
        vo.setCreateTime(material.getCreateTime());
        return vo;
    }

    private OssDTO requireOss(Long ossId) {
        List<OssDTO> files = ossService.selectByIds(String.valueOf(ossId));
        if (files == null || files.isEmpty()) throw new ServiceException("OSS文件不存在或无权访问");
        return files.get(0);
    }

    private IndustryFundMaterial requireMaterial(Long id) {
        IndustryFundMaterial material = materialMapper.selectById(id);
        if (material == null) throw new ServiceException("项目材料不存在");
        return material;
    }
}
