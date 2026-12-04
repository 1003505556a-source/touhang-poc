package org.ruoyi.domain.vo.financialreport;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.ruoyi.domain.entity.financialreport.FinancialReportResult;

import java.util.Date;

/**
 * 财报分析结果管理视图。
 */
@Data
@AutoMapper(target = FinancialReportResult.class)
public class FinancialReportResultVo {
    private Long id;
    private Long sessionId;
    private String reportId;
    private String fileName;
    private String modelName;
    private String companyName;
    private String reportPeriod;
    private String revenueGrowth;
    private String adjustedNetProfitGrowth;
    private String weightedRoe;
    private String debtAssetRatio;
    private String operatingCashFlow;
    private String inventoryReceivableTurnoverDays;
    private String coreRiskTags;
    private String dueDiligenceRating;
    private String reportContent;
    private Date createTime;
    private Long totalTokens;
    private Long durationMs;
}
