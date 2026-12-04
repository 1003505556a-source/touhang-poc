package org.ruoyi.service.financialreport;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.core.utils.MapstructUtils;
import org.ruoyi.common.core.utils.StringUtils;
import org.ruoyi.common.json.utils.JsonUtils;
import org.ruoyi.common.mybatis.core.page.PageQuery;
import org.ruoyi.common.mybatis.core.page.TableDataInfo;
import org.ruoyi.common.tenant.helper.TenantHelper;
import org.ruoyi.domain.bo.financialreport.FinancialReportAnalyzeBo;
import org.ruoyi.domain.entity.financialreport.FinancialReportResult;
import org.ruoyi.domain.vo.financialreport.FinancialReportResultVo;
import org.ruoyi.mapper.financialreport.FinancialReportResultMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 财报分析结果归档与后台查询服务。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FinancialReportResultService {

    private final FinancialReportResultMapper mapper;

    public TableDataInfo<FinancialReportResultVo> page(
        String companyName,
        String reportPeriod,
        PageQuery pageQuery
    ) {
        LambdaQueryWrapper<FinancialReportResult> wrapper = new LambdaQueryWrapper<FinancialReportResult>()
            .select(
                FinancialReportResult::getId,
                FinancialReportResult::getSessionId,
                FinancialReportResult::getReportId,
                FinancialReportResult::getFileName,
                FinancialReportResult::getModelName,
                FinancialReportResult::getCompanyName,
                FinancialReportResult::getReportPeriod,
                FinancialReportResult::getRevenueGrowth,
                FinancialReportResult::getAdjustedNetProfitGrowth,
                FinancialReportResult::getWeightedRoe,
                FinancialReportResult::getDebtAssetRatio,
                FinancialReportResult::getOperatingCashFlow,
                FinancialReportResult::getInventoryReceivableTurnoverDays,
                FinancialReportResult::getCoreRiskTags,
                FinancialReportResult::getDueDiligenceRating,
                FinancialReportResult::getMetadataJson,
                FinancialReportResult::getCreateTime
            )
            .like(StringUtils.isNotBlank(companyName), FinancialReportResult::getCompanyName, companyName)
            .like(StringUtils.isNotBlank(reportPeriod), FinancialReportResult::getReportPeriod, reportPeriod)
            .orderByDesc(FinancialReportResult::getCreateTime)
            .orderByDesc(FinancialReportResult::getId);
        Page<FinancialReportResult> page = mapper.selectPage(pageQuery.build(), wrapper);
        Page<FinancialReportResultVo> result = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        result.setRecords(page.getRecords().stream().map(this::toVo).toList());
        return TableDataInfo.build(result);
    }

    public FinancialReportResultVo get(Long id) {
        return toVo(requireResult(id));
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Collection<Long> ids) {
        List<FinancialReportResult> existing = mapper.selectByIds(ids);
        if (existing.size() != ids.size()) {
            throw new ServiceException("部分财报分析结果不存在或无权访问");
        }
        mapper.deleteByIds(ids);
    }

    /**
     * 将一次成功的聊天财报分析归档。reportId 在租户内唯一，避免 SSE 重试产生重复记录。
     */
    public void saveGeneratedResult(
        FinancialReportAnalyzeBo bo,
        Long userId,
        String modelName,
        String content,
        String reportId,
        Map<String, Object> metadata
    ) {
        if (StringUtils.isBlank(reportId)) {
            log.warn("财报分析已完成但缺少 reportId，跳过后台结果归档, uploadId={}", bo.getUploadId());
            return;
        }
        FinancialReportSummaryExtractor.Summary summary = FinancialReportSummaryExtractor.extract(
            bo.getFileName(), content
        );
        FinancialReportResult entity = mapper.selectOne(
            new LambdaQueryWrapper<FinancialReportResult>()
                .eq(FinancialReportResult::getReportId, reportId)
                .last("limit 1")
        );
        boolean creating = entity == null;
        if (creating) {
            entity = new FinancialReportResult();
            entity.setTenantId(TenantHelper.getTenantId());
            entity.setReportId(reportId);
            entity.setDelFlag("0");
        }
        entity.setUserId(userId);
        entity.setSessionId(bo.getSessionId());
        entity.setUploadId(bo.getUploadId());
        entity.setFileName(bo.getFileName());
        entity.setModelName(modelName);
        entity.setCompanyName(summary.companyName());
        entity.setReportPeriod(summary.reportPeriod());
        entity.setRevenueGrowth(summary.revenueGrowth());
        entity.setAdjustedNetProfitGrowth(summary.adjustedNetProfitGrowth());
        entity.setWeightedRoe(summary.weightedRoe());
        entity.setDebtAssetRatio(summary.debtAssetRatio());
        entity.setOperatingCashFlow(summary.operatingCashFlow());
        entity.setInventoryReceivableTurnoverDays(summary.inventoryReceivableTurnoverDays());
        entity.setCoreRiskTags(summary.coreRiskTags());
        entity.setDueDiligenceRating(summary.dueDiligenceRating());
        entity.setReportContent(content);
        entity.setMetadataJson(JsonUtils.toJsonString(metadata == null ? Map.of() : metadata));
        if (creating) {
            entity.setCreateBy(userId);
            mapper.insert(entity);
        } else {
            entity.setUpdateBy(userId);
            mapper.updateById(entity);
        }
    }

    private FinancialReportResult requireResult(Long id) {
        FinancialReportResult entity = mapper.selectById(id);
        if (entity == null) {
            throw new ServiceException("财报分析结果不存在或无权访问");
        }
        return entity;
    }

    private FinancialReportResultVo toVo(FinancialReportResult entity) {
        FinancialReportResultVo vo = MapstructUtils.convert(entity, FinancialReportResultVo.class);
        Map<String, Object> metadata = JsonUtils.parseObject(entity.getMetadataJson(), Map.class);
        if (metadata != null) {
            vo.setTotalTokens(toLong(metadata.get("total_tokens")));
            vo.setDurationMs(toLong(metadata.get("duration_ms")));
        }
        return vo;
    }

    /**
     * 兼容 Python 财报服务返回的字符串数值，以及后端直接写入的数值类型。
     */
    private Long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && StringUtils.isNotBlank(text)) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException exception) {
                log.warn("财报统计指标格式无效, value={}", text);
            }
        }
        return null;
    }
}
