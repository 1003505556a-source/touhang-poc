package org.ruoyi.service.financialreport;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FinancialReportSummaryExtractorTest {

    @Test
    void extractsManagementMetricsFromNineDimensionReport() {
        String report = """
            # 宁德时代2025年年度报告 专业财报分析

            ## 一、核心结论
            全年营收4237亿元（+17%），综合评分：8.5/10。

            ## 二、盈利能力
            扣非归母净利润同比增长38.6%。

            ## 三、资产运营效率
            存货周转天数从70天跳升至90天，应收账款周转天数为60.5天。

            ## 四、现金流与财务结构
            经营现金流净额1332亿元，盈利质量优秀。

            ## 五、偿债能力
            资产负债率从2022年70.81%降至61.94%。

            ## 六、净资产收益率（ROE）
            加权平均净资产收益率为24.91%。

            ## 八、成长性与产业基金投资价值
            投资就绪度：建议进入专项尽调。

            ## 九、风险提示
            P1级：存货周转恶化、产能扩张消化风险。
            P2级：预计负债增长。
            """;

        FinancialReportSummaryExtractor.Summary summary =
            FinancialReportSummaryExtractor.extract("宁德时代2025年年度报告.pdf", report);

        assertEquals("宁德时代", summary.companyName());
        assertEquals("2025年年度", summary.reportPeriod());
        assertEquals("+17%", summary.revenueGrowth());
        assertEquals("38.6%", summary.adjustedNetProfitGrowth());
        assertEquals("24.91%", summary.weightedRoe());
        assertEquals("61.94%", summary.debtAssetRatio());
        assertEquals("1332亿元", summary.operatingCashFlow());
        assertEquals("存货 90天 / 应收 60.5天", summary.inventoryReceivableTurnoverDays());
        assertTrue(summary.coreRiskTags().contains("存货周转恶化"));
        assertEquals("建议进入专项尽调", summary.dueDiligenceRating());
    }

    @Test
    void usesExplicitMissingValuesInsteadOfInventingMetrics() {
        FinancialReportSummaryExtractor.Summary summary =
            FinancialReportSummaryExtractor.extract("某科技公司半年度报告.pdf", "# 某科技公司 财报分析");

        assertEquals("某科技公司", summary.companyName());
        assertEquals("未披露", summary.revenueGrowth());
        assertEquals("未披露", summary.operatingCashFlow());
        assertEquals("未评级", summary.dueDiligenceRating());
    }

    @Test
    void preservesNegativeDirectionWhenReportWritesDeclineWithoutMinusSign() {
        String report = "营业收入同比下降12.3%，扣非净利润同比下滑8%。";

        FinancialReportSummaryExtractor.Summary summary =
            FinancialReportSummaryExtractor.extract("某公司2025年年度报告.pdf", report);

        assertEquals("-12.3%", summary.revenueGrowth());
        assertEquals("-8%", summary.adjustedNetProfitGrowth());
    }

    @Test
    void extractsRiskLabelsFromMarkdownMatrix() {
        String report = """
            ## 九、风险提示
            | 等级 | 风险事项 | 财务证据 | 监测触发器 |
            | --- | --- | --- | --- |
            | P1 | 短期偿债缺口 | 第120页 | 现金短债比低于1 |
            | P2 | 存货周转恶化、应收回款放缓 | 第88页 | 周转天数上升 |
            """;

        FinancialReportSummaryExtractor.Summary summary =
            FinancialReportSummaryExtractor.extract("某公司2025年年度报告.pdf", report);

        assertTrue(summary.coreRiskTags().contains("短期偿债缺口"));
        assertTrue(summary.coreRiskTags().contains("存货周转恶化"));
        assertTrue(summary.coreRiskTags().contains("应收回款放缓"));
    }
}
