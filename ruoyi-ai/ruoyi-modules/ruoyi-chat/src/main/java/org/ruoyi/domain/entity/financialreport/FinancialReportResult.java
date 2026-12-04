package org.ruoyi.domain.entity.financialreport;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.ruoyi.common.tenant.core.TenantEntity;

import java.io.Serial;

/**
 * 企业财报分析结果。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("industry_fund_financial_report")
public class FinancialReportResult extends TenantEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long userId;
    private Long sessionId;
    private String uploadId;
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
    private String metadataJson;

    @TableLogic
    private String delFlag;
}
