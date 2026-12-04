package org.ruoyi.service.industryfund;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.core.service.OssService;
import org.ruoyi.common.core.utils.StringUtils;
import org.ruoyi.common.tenant.helper.TenantHelper;
import org.ruoyi.domain.entity.industryfund.IndustryFundMaterial;
import org.ruoyi.factory.ResourceLoaderFactory;
import org.ruoyi.mapper.industryfund.IndustryFundMaterialMapper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;

@Slf4j
@Service
@RequiredArgsConstructor
public class IndustryFundMaterialParserService {
    private final IndustryFundMaterialMapper materialMapper;
    private final OssService ossService;
    private final ResourceLoaderFactory resourceLoaderFactory;

    @Async("industryFundMaterialParseExecutor")
    public void parseAsync(Long materialId, String tenantId) {
        TenantHelper.dynamic(tenantId, () -> parse(materialId));
    }

    private void parse(Long materialId) {
        int claimed = materialMapper.update(null, Wrappers.<IndustryFundMaterial>lambdaUpdate()
            .set(IndustryFundMaterial::getParseStatus, "PARSING")
            .eq(IndustryFundMaterial::getId, materialId)
            .eq(IndustryFundMaterial::getParseStatus, "WAITING"));
        if (claimed == 0) {
            return;
        }

        try {
            IndustryFundMaterial material = materialMapper.selectById(materialId);
            if (material == null) {
                return;
            }
            byte[] bytes = ossService.downloadBytes(material.getOssId());
            String content = resourceLoaderFactory.getLoaderByFileType(material.getFileType())
                .getContent(new ByteArrayInputStream(bytes));
            if (StringUtils.isBlank(content)) {
                throw new ServiceException("未从材料中提取到可读文本");
            }
            finish(materialId, "COMPLETED", 100, content, null);
        } catch (Exception error) {
            log.warn("产业基金材料解析失败，材料 ID: {}", materialId, error);
            String message = StringUtils.defaultIfBlank(error.getMessage(), "材料解析失败");
            finish(materialId, "FAILED", 0, null, StringUtils.substring(message, 0, 1000));
        }
    }

    private void finish(Long materialId, String status, int progress, String content, String error) {
        materialMapper.update(null, Wrappers.<IndustryFundMaterial>lambdaUpdate()
            .set(IndustryFundMaterial::getParseStatus, status)
            .set(IndustryFundMaterial::getParseProgress, progress)
            .set(IndustryFundMaterial::getParsedContent, content)
            .set(IndustryFundMaterial::getParseError, error)
            .eq(IndustryFundMaterial::getId, materialId)
            .eq(IndustryFundMaterial::getParseStatus, "PARSING"));
    }
}
