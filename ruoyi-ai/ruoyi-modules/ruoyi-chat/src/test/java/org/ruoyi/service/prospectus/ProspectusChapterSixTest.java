package org.ruoyi.service.prospectus;

import cn.hutool.extra.spring.SpringUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.ruoyi.common.chat.domain.vo.chat.ChatModelVo;
import org.ruoyi.config.FinancialReportAgentProperties;
import org.ruoyi.factory.ChatServiceFactory;
import org.ruoyi.service.chat.AbstractChatService;
import org.ruoyi.service.chat.impl.provider.DeepseekServiceImpl;
import org.springframework.context.support.GenericApplicationContext;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.ruoyi.service.prospectus.ProspectusContent.*;

@Tag("dev")
class ProspectusChapterSixTest {
    @Test
    void publishesCurrentBondSnapshotWithoutConvertingZeroBalanceToRepayment() {
        var evidence = List.of(new Source("M1-1", "相同发行人 2026-11-06.xlsx", "工作表 相同发行人 第 1–4 行", """
            1 | 序号 | 证券代码 | 证券简称 | 当前余额(亿元) | 起息日期 | 到期日期 | 发行期限 | 票面利率(发行时)%
            2 | 1 | 032680084.IB | 26发行人PPN001 | 11.0000 | 2026-02-04 | 2031-02-04 | 5.0000 | 2.1000
            3 | 2 | 129999.SH | 旧债 | 0.0000 | 2020-01-01 | 2025-01-01 | 5.0000 | 3.1000
            4 | 数据来源：Wind
            """));
        var snapshot = ProspectusChapterSeven.read(evidence);
        assertNotNull(snapshot);
        assertEquals(1, snapshot.bonds().size());
        var header = List.of("序号", "债券简称", "规模", "日期", "期限", "余额", "利率");
        var chapter = new Chapter("c7", "第七章 发行人资信状况", List.of(
            new Block("a", "text", "旧余额100亿元。", null, false, "", List.of()),
            new Block("b", "text", "表7-3：境内存续债券", null, false, "", List.of()),
            new Block("c", "table", "", List.of(header, header), false, "", List.of()),
            new Block("d", "text", "表7-4：境外存续债券", null, false, "", List.of()),
            new Block("e", "table", "", List.of(header, header), false, "", List.of()),
            new Block("f", "text", "不存在延迟支付。", null, false, "", List.of())), false, 1);
        var written = ProspectusChapterSeven.fill(chapter, snapshot, 2);
        assertNotNull(written);
        assertTrue(written.blocks().get(0).text().contains("11亿元"));
        assertEquals("032680084.IB", written.blocks().get(2).rows().get(1).get(0));
        assertEquals(1, written.blocks().get(4).rows().size());
        assertEquals(List.of("f"), written.omittedBlockIds());
    }

    @Test
    void rollsReceivableCaptionsAndExportsOnlyVerifiedCurrentDetailRows() throws Exception {
        var documents = new ProspectusDocuments(new FinancialReportAgentProperties());
        byte[] template;
        try (var doc = new XWPFDocument(); var bytes = new ByteArrayOutputStream()) {
            paragraph(doc, "第六章 发行人主要财务状况");
            paragraph(doc, "表6-14：截至2021年12月31日发行人应收账款前五大明细");
            detailFixture(doc);
            paragraph(doc, "截至2021年末，旧客户欠款共计100万元。");
            paragraph(doc, "表6-15：截至2020年12月31日发行人应收账款前五大明细");
            detailFixture(doc);
            paragraph(doc, "表6-55：截至2021年12月31日发行人短期借款明细");
            table(doc, "借款单位", "金额", "借款日期");
            doc.write(bytes);
            template = bytes.toByteArray();
        }
        String report = "发行人2024年度经审计财务报告.pdf";
        var sources = List.of(
            new Source("M1-1", report, "第 2 页", "一、审计意见\n我们审计了2024年的财务报表。"),
            new Source("M1-2", report, "第 17 页", "（本附注金额单位均为人民币元）"),
            new Source("M1-3", report, "第 42 页", """
                2024年1月1日—2024年12月31日
                八、合并财务报表重要项目注释
                4.按欠款方归集的期末余额前五名的应收账款情况
                债务人名称    账面余额   比例（%）
                甲公司    100,000.00    20.00
                乙公司    100,000.00    20.00
                丙公司    100,000.00    20.00
                """),
            new Source("M1-4", report, "第 43 页", """
                债务人名称    账面余额   比例（%）
                丁公司    100,000.00    20.00
                戊公司    50,000.00    10.00
                合    计    450,000.00    90.00
                """),
            new Source("M2-1", "发行人2023年度经审计财务报告.pdf", "第 2 页",
                "一、审计意见\n我们审计了2023年的财务报表。")
        );
        var chapter = new ProspectusChapterSix(sources, "").prepare(documents.scopedChapters(template, "chapter-6").get(0));
        var tables = chapter.blocks().stream().filter(Block::table).toList();
        assertEquals(7, tables.get(0).rows().size());
        assertEquals("甲公司", tables.get(0).rows().get(1).get(0));
        assertEquals("45.00", tables.get(0).rows().get(6).get(2));
        assertEquals(1, tables.get(1).rows().size());
        assertTrue(chapter.blocks().stream().anyMatch(b -> b.text().contains("截至2023年12月31日")));
        byte[] result = documents.exportTemplate(template, List.of(), List.of(chapter));
        try (var doc = new XWPFDocument(new ByteArrayInputStream(result))) {
            assertEquals(7, doc.getTables().get(0).getRows().size());
            assertEquals(1, doc.getTables().get(1).getRows().size());
            assertTrue(doc.getTables().stream().noneMatch(t -> t.getText().contains("旧客户")));
            assertTrue(doc.getParagraphs().stream().noneMatch(p -> p.getText().contains("截至2021年")));
        }
    }

    private static void detailFixture(XWPFDocument doc) {
        var table = doc.createTable(7, 6);
        List<String> headers = List.of("单位名称", "是否为关联方", "期末余额", "比例", "账龄", "欠款性质");
        for (int i = 0; i < headers.size(); i++) table.getRow(0).getCell(i).setText(headers.get(i));
        for (int row = 1; row < 7; row++) table.getRow(row).getCell(0).setText("旧客户");
    }

    @Test
    void leavesDisputedCashFlowPendingAndDoesNotReadTruncatedGroupingAsCents() {
        String name = "发行人2024年度经审计财务报告.pdf";
        var reports = List.of(
            new Source("M1-1", name, "第 5 页（OCR）", """
                合并资产负债表
                2024年12月31日 单位：元 期末余额 期初余额
                货币资金    10,000.00    20,000.00
                """),
            new Source("M1-2", name, "第 8 页（OCR）", """
                合并现金流量表
                2024年度    2023年度
                经营活动产生的现金流量净额    30,000.00    20,000.00
                投资活动产生的现金流量净额    1,83    20,000.00
                """),
            new Source("M1-3", name, "第 17 页", "（本附注金额单位均为人民币元）"),
            new Source("M1-4", name, "第 63 页", """
                八、合并财务报表重要项目注释
                （四十九）合并现金流量表
                1.现金流量表补充资料
                本期发生额    上期发生额
                经营活动产生的现金流量净额    35,000.00    20,000.00
                """)
        );
        var statements = new ProspectusMainStatements(reports, List.of(2024, 2023), null);
        var facts = statements.facts();
        var current = facts.stream().filter(f -> f.table() == 6 && f.year() == 2024).findFirst().orElseThrow();
        assertEquals("主表与附注金额不一致", current.status());
        assertNull(current.filledWan());
        assertEquals(2, current.evidence().size());
        assertTrue(facts.stream().noneMatch(f -> f.item().equals("投资活动产生的现金流量净额")));
        var withTruncatedCurrent = reports.stream()
            .map(s -> new Source(s.reference(), s.fileName(), s.location(), s.text().replace("30,000.00", "1,83"))).toList();
        var recovered = new ProspectusMainStatements(withTruncatedCurrent, List.of(2024, 2023), null).facts();
        var prior = recovered.stream().filter(f -> f.table() == 6 && f.year() == 2023).findFirst().orElseThrow();
        assertEquals("2.00", prior.filledWan().toPlainString());
        assertEquals(2, prior.evidence().size());
    }

    @Test
    void reusesConsolidatedIncomeNotesForTheProfitAnalysisTable() {
        String name = "发行人2024年度经审计财务报告.pdf";
        var reports = List.of(
            new Source("M1-1", name, "第 17 页", "（本附注金额单位均为人民币元）"),
            new Source("M1-2", name, "第 60 页", """
                八、合并财务报表重要项目注释
                （三十八）营业收入、营业成本
                本期发生额    上期发生额
                项目    收入    成本    收入    成本
                主营业务小计    90,000.00    60,000.00    65,000.00    55,000.00
                合    计    100,000.00    75,000.00    80,000.00    60,000.00
                九、母公司财务报表主要项目注释
                （三）营业收入、营业成本
                本期发生额    上期发生额
                项目    收入    成本    收入    成本
                合    计    35,000.00    30,000.00    25,000.00    22,000.00
                """)
        );
        var statements = new ProspectusMainStatements(reports, List.of(2024, 2023), null);
        var table = new Block("t", "table", "", List.of(List.of("项目", "2024年度", "2023年度"),
            List.of("营业收入", "待补充", "待补充"), List.of("毛利率", "待补充", "待补充")), false, "", List.of());
        var analysis = statements.fill(table, 47, List.of(2024, 2023), null);
        assertEquals(List.of("营业收入", "10.00", "8.00"), analysis.rows().get(1));
        assertEquals(List.of("毛利率", "25.00", "25.00"), analysis.rows().get(2));
        assertEquals(2, statements.facts().stream().filter(f -> f.table() == 5 && f.item().equals("营业收入")).count());
    }

    @Test
    void readsComparableNetAssetValuesAndReconcilesDeferredExpenseMovements() {
        String name = "发行人2024年度经审计财务报告.pdf";
        var reports = List.of(
            new Source("M1-1", name, "第 17 页", "（本附注金额单位均为人民币元）"),
            new Source("M1-2", name, "第 45 页", "八、合并财务报表重要项目注释\n（六）存货\n期末数    期初数"),
            new Source("M1-3", name, "第 46 页", """
                账面余额    跌价准备    账面价值    账面余额    跌价准备    账面价值
                合    计    100,000.00    10,000.00    90,000.00    90,000.00    20,000.00    70,000.00
                （七）合同资产
                期末余额    期初余额
                账面余额    减值准备    账面价值    账面余额    减值准备    账面价值
                合    计    55,000.00    55,000.00    15,000.00    15,000.00
                """),
            new Source("M1-4", name, "第 51 页", """
                （十六）长期待摊费用
                项目    期初余额    本期增加额    本期摊销额    其他减少额    期末余额
                合    计    80,000.00    50,000.00    10,000.00    115,000.00
                合    计    80,000.00    50,000.00    10,000.00    120,000.00
                """),
            new Source("M2-1", "发行人2025年半年度财务报表.pdf", "第 1 页（OCR）",
                "合并资产负债表\n2025年6月30日 单位：元 期末余额 期初余额\n长期待排费用    140,000.00    120,000.00")
        );
        var statements = new ProspectusMainStatements(reports, List.of(2024, 2023), java.time.YearMonth.of(2025, 6));
        var facts = statements.facts();
        assertEquals("7.00", facts.stream().filter(f -> f.year() == 2023 && f.item().equals("存货"))
            .findFirst().orElseThrow().filledWan().toPlainString());
        assertEquals("1.50", facts.stream().filter(f -> f.year() == 2023 && f.item().equals("合同资产"))
            .findFirst().orElseThrow().filledWan().toPlainString());
        assertEquals("8.00", facts.stream().filter(f -> f.year() == 2023 && f.item().equals("长期待摊费用"))
            .findFirst().orElseThrow().filledWan().toPlainString());
        assertEquals("14.00", facts.stream().filter(f -> f.interim() && f.item().equals("长期待摊费用"))
            .findFirst().orElseThrow().filledWan().toPlainString());
        assertTrue(facts.stream().noneMatch(f -> f.item().equals("长期待排费用")));
    }

    @Test
    void fillsTheConsolidatedComparativeFromItsNotesWithoutMixingParentOrRestrictedCash() {
        String name = "发行人2024年度经审计的财务报告.pdf";
        var report = List.of(
            new Source("M1-1", name, "第 5 页（OCR）",
                "合并资产负债表\n2024年12月31日 单位：元 期末余额 期初余额\n货币资金    2,623,070,310.95"),
            new Source("M1-2", name, "第 11 页（OCR）",
                "母公司资产负债表\n2024年12月31日 单位：元 期末余额 期初余额\n货币资金    2,079,682,015.08   2,340,911,869.17"),
            new Source("M1-3", name, "第 17 页", "（本附注金额单位均为人民币元）"),
            new Source("M1-4", name, "第 40 页", "八、合并财务报表重要项目注释\n（一）货币资金\n项目  期末余额  期初余额"),
            new Source("M1-5", name, "第 41 页", """
                项目   期末余额   期初余额
                合      计   2,623,070,310.95   3,224,179,145.53
                受限制的货币资金明细如下：
                项目   期末余额   期初余额
                合      计   109,249,844.68   286,299,634.43
                九、母公司财务报表主要项目注释
                （一）货币资金
                项目   期末余额   期初余额
                合      计   2,079,682,015.08   2,340,911,869.17
                """)
        );
        var statements = new ProspectusMainStatements(report, List.of(2024, 2023), null);
        var table = new Block("table", "table", "", List.of(List.of("项目", "2024年末", "2023年末"),
            List.of("货币资金", "待补充", "待补充")), false, "", List.of());
        var consolidated = statements.fill(table, 4, List.of(2024, 2023), null);
        var parent = statements.fill(table, 7, List.of(2024, 2023), null);
        assertEquals("322,417.91", consolidated.rows().get(1).get(2));
        assertEquals("234,091.19", parent.rows().get(1).get(2));
        var fact = statements.facts().stream().filter(f -> f.table() == 4 && f.year() == 2023).findFirst().orElseThrow();
        assertEquals("322417.91", fact.filledWan().toPlainString());
        assertTrue(fact.selectedSources().get(0).contains("第 41 页"));
        assertEquals(1, fact.evidence().size());
    }

    @Test
    void fillsAuditAndPreparationBasisFromAnnualReportPages() {
        String name = "发行人2024年度经审计的财务报告.pdf";
        var sources = List.of(
            new Source("M1-2", name, "第 2 页（OCR）",
                "某某会计师事务所（特殊普通合伙）\n某某审字[2025]第2-00829号\n"
                    + "一、审计意见\n我们审计了发行人2024年12月31日的财务报表。\n"
                    + "我们认为，后附的财务报表在所有重大方面按照企业会计准则的规定编制，公允反映了财务状况。\n"
                    + "二、形成审计意见的基础\n我们按照审计准则执行了审计。"),
            new Source("M1-17", name, "第 17 页",
                "二、财务报表的编制基础\n财务报表以持续经营为基础，根据实际发生的交易和事项，按照企业会计准则编制。\n"
                    + "三、遵循企业会计准则的声明"),
            new Source("M2-1", "发行人2025年半年度财务报表.pdf", "第 1 页", "2025年6月30日合并资产负债表")
        );
        var updated = new ProspectusChapterSix(sources, "2026").standalone("client-finance");
        var opinion = updated.stream().filter(b -> b.id().equals("client-finance-report-0")).findFirst().orElseThrow();
        var basis = updated.stream().filter(b -> b.id().equals("client-finance-report-1")).findFirst().orElseThrow();
        assertTrue(opinion.text().contains("2024年度"));
        assertTrue(opinion.text().contains("无保留意见"));
        assertTrue(opinion.text().contains("2-00829"));
        assertFalse(opinion.text().contains("2025年度"));
        assertTrue(opinion.sources().get(0).contains("第 2 页"));
        assertTrue(basis.text().contains("持续经营"));
        assertTrue(basis.sources().get(0).contains("第 17 页"));
        assertTrue(ProspectusChapterSix.structured(opinion));
    }

    @Test
    void buildsFirstIssueEvidenceWithoutTemplateAndKeepsSourcesAcrossWorkbookChunks() {
        String name = "发行人_2025年年度报告.pdf";
        var sources = List.of(
            new Source("M1-1", name, "第 107 页", "2025年年度报告全文\n审计意见类型 标准无保留意见"),
            new Source("M1-2", name, "第 111 页",
                "1、合并资产负债表\n2025年12月31日 单位：千元\n项目  期末余额  期初余额\n货币资金    333,512,927    303,511,993"),
            new Source("M2-1", "债券台账.xlsx", "工作表 明细 第 1–1 行",
                "1 | 披露时点 | 发行主体 | 债券代码 | 债券名称 | 币种 | 金额单位 | 发行金额 | 存续余额"),
            new Source("M2-2", "债券台账.xlsx", "工作表 明细 第 2–2 行",
                "2 | 2025-12-31 | 发行人有限公司 | 250001 | 25发行人01 | 人民币 | 万元 | 20000 | 15000"),
            new Source("M3-1", "附注明细.xlsx", "工作表 应收 第 1–2 行",
                "1 | 披露表 | 期间 | 口径 | 项目 | 币种 | 金额单位 | 金额\n"
                    + "2 | 应收账款 | 2025年末 | 合并 | 客户甲 | 人民币 | 万元 | 120"));
        var data = ProspectusFinancialData.extract(2, sources);
        assertEquals(2, data.sourceRevision());
        var cash = data.facts().stream().filter(fact -> fact.year() == 2025 && fact.item().equals("货币资金")).findFirst().orElseThrow();
        assertEquals("333,512,927", cash.evidence().get(0).raw());
        assertEquals("千元", cash.evidence().get(0).unit());
        assertEquals("第 111 页", cash.evidence().get(0).location());
        assertEquals("33,351,292.70", data.mainStatements().stream().filter(Block::table).findFirst().orElseThrow().rows().get(1).get(1));
        assertEquals("15000", data.debtRows().get(0).balance());
        assertEquals("", data.debtRows().get(0).redeemed());
        assertEquals("120", data.financialDetails().get(1).rows().get(1).get(5));
        assertEquals(List.of("client-finance", "client-debt"), ProspectusService.materialTargets(List.of("七", "六")));
    }

    @Test
    void latestDraftSelectsSixAndSevenFromTemplateAndKeepsEarlierChapters() throws Exception {
        var documents = new ProspectusDocuments(new FinancialReportAgentProperties());
        byte[] template;
        try (var doc = new XWPFDocument(); var bytes = new ByteArrayOutputStream()) {
            paragraph(doc, "第六章 发行人主要财务状况");
            paragraph(doc, "表6-4：各报告期末发行人合并资产负债表");
            table(doc, "项目", "2021年12月31日", "2020年12月31日");
            paragraph(doc, "第七章 企业资信状况");
            paragraph(doc, "一、评级情况");
            paragraph(doc, "此前信用评级");
            paragraph(doc, "二、发行人直接债务融资工具发行及偿还情况");
            paragraph(doc, "旧模板债券情况");
            paragraph(doc, "三、其他情况");
            paragraph(doc, "其他披露");
            doc.write(bytes);
            template = bytes.toByteArray();
        }
        var layout = documents.scopedChapters(template, "latest");
        var chosen = ProspectusService.selectLatestChapters(layout, List.of("六", "七"));
        assertEquals(List.of("六", "七"), chosen.stream().map(ProspectusScope::number).toList());
        assertTrue(chosen.get(1).blocks().stream().anyMatch(b -> b.text().contains("债券情况")));
        assertTrue(chosen.get(1).blocks().stream().noneMatch(b -> b.text().contains("信用评级") || b.text().contains("其他披露")));
        assertThrows(org.ruoyi.common.core.exception.ServiceException.class,
            () -> ProspectusService.selectLatestChapters(layout, List.of()));
        var earlier = new Chapter("client-risk", "第二章 风险提示及说明", List.of(), true, 1);
        assertEquals(List.of(earlier, chosen.get(0)), ProspectusService.mergeLatest(List.of(earlier), layout,
            java.util.Map.of(chosen.get(0).id(), chosen.get(0))));
    }

    @Test
    void usesUploadedPeriodsAndRemovesOldTransitionFromDraftAndExport() throws Exception {
        var documents = new ProspectusDocuments(new FinancialReportAgentProperties());
        byte[] template;
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            paragraph(doc, "第六章 发行人主要财务状况");
            paragraph(doc, "（三）发行人近年会计政策和会计估计变更");
            paragraph(doc, "会计政策变更情况");
            paragraph(doc, "1）首次执行日前后金融资产分类和计量对比表");
            table(doc, "项目", "2020年12月31日（变更前）", "2021年1月1日（变更后）");
            paragraph(doc, "4、发行人合并范围变化情况");
            paragraph(doc, "二、发行人历史财务数据");
            paragraph(doc, "表6-4：近两年末发行人合并资产负债表");
            paragraph(doc, "单位：万元");
            table(doc, "项目", "2021年12月31日", "2020年12月31日");
            doc.write(bytes);
            template = bytes.toByteArray();
        }
        var finance = new ProspectusChapterSix(List.of(
            new Source("M1-2", "发行人2023年度经审计财务报告.pdf", "第 2 页", "审计意见：我们审计了2023年12月31日的财务报表"),
            new Source("M2-2", "发行人2024年度经审计财务报告.pdf", "第 2 页", "审计意见：我们审计了2024年12月31日的财务报表"),
            new Source("M3-1", "发行人2025年半年度财务报表.pdf", "第 1 页", "2025年6月30日合并资产负债表")),
            "1");
        assertTrue(finance.period().contains("2023年度、2024年度"));
        assertTrue(finance.period().contains("2025年1—6月"));
        var chapter = finance.prepare(documents.scopedChapters(template, "chapter-6").get(0));
        assertEquals(2, chapter.omittedBlockIds().size());
        var statement = chapter.blocks().stream().filter(Block::table).findFirst().orElseThrow();
        assertEquals(List.of("项目", "2025年6月30日", "2024年12月31日", "2023年12月31日"), statement.rows().get(0));
        assertEquals(List.of("货币资金", "待补充", "待补充", "待补充"), statement.rows().get(1));
        byte[] result = documents.exportTemplate(template, List.of(), List.of(chapter));
        try (var doc = new XWPFDocument(new ByteArrayInputStream(result))) {
            assertEquals(1, doc.getTables().size());
            assertEquals(4, doc.getTables().get(0).getRow(0).getTableCells().size());
            var grid = doc.getTables().get(0).getCTTbl().getTblGrid();
            assertEquals(4, grid.sizeOfGridColArray());
            assertEquals(9000, grid.getGridColList().stream().mapToInt(col -> Integer.parseInt(col.getW().toString())).sum());
            assertTrue(doc.getParagraphs().stream().noneMatch(p -> p.getText().contains("首次执行日前后")));
            assertTrue(doc.getParagraphs().stream().anyMatch(p -> p.getText().startsWith("工作稿取数提示")));
        }
    }

    @Test
    void readsFinancialStatementsInsideListedCompanyAnnualReport() {
        var name = "发行人_2025年年度报告(1).pdf";
        var reports = List.of(
            new Source("M1-1", name, "第 107 页", "2025年年度报告全文\n审计意见类型 标准无保留意见"),
            new Source("M1-2", name, "第 111 页",
                "1、合并资产负债表\n2025年12月31日 单位：千元\n项目  期末余额  期初余额\n货币资金    333,512,927    303,511,993"),
            new Source("M1-3", name, "第 112 页",
                "所有者权益合计    100,000    90,000\n2、母公司资产负债表\n2025年12月31日 单位：千元\n货币资金    100    90"));
        assertTrue(new ProspectusChapterSix(reports, "").period().contains("2025年度"));
        var table = new Block("t", "table", "", List.of(List.of("项目", "2025年12月31日"),
            List.of("货币资金", "待补充")), false, "", List.of());
        var reader = new ProspectusMainStatements(reports, List.of(2025), null);
        assertEquals("33,351,292.70", reader.fill(table, 4, List.of(2025), null).rows().get(1).get(1));
        assertEquals("10.00", reader.fill(table, 7, List.of(2025), null).rows().get(1).get(1));
    }

    @Test
    void fillsOnlyIdentifiedColumnsAndKeepsConflictingAmountsPending() {
        var reports = List.of(
            new Source("M1-1", "发行人2023年度经审计财务报告.pdf", "第 1 页（OCR）",
                "合并资产负债表\n2023年12月31日 单位：人民币元\n期末余额  期初余额\n货币资金    320,000.00    300,000.00"),
            new Source("M2-1", "发行人2024年度经审计财务报告.pdf", "第 1 页（OCR）",
                "合并资产负债表\n2024年12月31日 单位：人民币元\n期末余额  期初余额\n货币资金    330,000.00    320,000.00"),
            new Source("M3-1", "发行人2025年半年度财务报表.pdf", "第 1 页（OCR）",
                "合并资产负债表\n2025年6月30日 单位：人民币元\n期末余额  期初余额\n货币资金    420,000.00    333,000.00\n存货    250,000.00"));
        var table = new Block("t", "table", "", List.of(
            List.of("项目", "2025年6月30日", "2024年12月31日", "2023年12月31日"),
            List.of("货币资金", "待补充", "待补充", "待补充"),
            List.of("存货", "待补充", "待补充", "待补充")), false, "", List.of());
        var result = new ProspectusMainStatements(reports, List.of(2024, 2023), java.time.YearMonth.of(2025, 6))
            .fill(table, 4, List.of(2024, 2023), java.time.YearMonth.of(2025, 6));
        assertEquals(List.of("货币资金", "42.00", "待补充", "32.00"), result.rows().get(1));
        assertEquals(table.rows().get(2), result.rows().get(2));
        assertTrue(result.note().contains("来源冲突 1 项"));
        assertTrue(result.sources().stream().anyMatch(ref -> ref.contains("比较列")));
    }

    @Test
    void repairsGroupedDigitsAndUsesExplicitStatementUnit() {
        var reports = List.of(new Source("M1-1", "发行人2024年度经审计财务报告.pdf", "第 1 页（OCR）",
            "合并资产负债表\n2024年12月31日 单位：人民币万元\n期末余额  期初余额\n其他应收款   附注   3,208 026.77}   2,346,354.06"));
        var table = new Block("t", "table", "", List.of(List.of("项目", "2024年12月31日"),
            List.of("其他应收款", "待补充")), false, "", List.of());
        var result = new ProspectusMainStatements(reports, List.of(2024), null).fill(table, 4, List.of(2024), null);
        assertEquals(List.of("其他应收款", "3,208,026.77"), result.rows().get(1));
        assertTrue(result.note().contains("1 项需对照原页复核"));
    }

    @Test
    void neverReusesOldSubsidiariesOrDatesWhenCurrentScopeCannotBeParsed() throws Exception {
        var documents = new ProspectusDocuments(new FinancialReportAgentProperties());
        byte[] template;
        try (var doc = new XWPFDocument(); var bytes = new ByteArrayOutputStream()) {
            paragraph(doc, "第六章 发行人主要财务状况");
            paragraph(doc, "4、发行人合并范围变化情况");
            paragraph(doc, "表6-1：截至2020年末发行人合并范围");
            table(doc, "序号", "企业名称", "级次", "企业性质", "注册资本", "持股比例");
            paragraph(doc, "表6-2：发行人2021年合并报表范围变化情况");
            table(doc, "序号", "公司名称", "增加或减少", "原因");
            paragraph(doc, "表6-3：截至2021年末发行人合并范围");
            table(doc, "序号", "企业名称", "级次", "企业性质", "注册资本", "持股比例");
            paragraph(doc, "二、发行人历史财务数据");
            doc.write(bytes);
            template = bytes.toByteArray();
        }
        var finance = new ProspectusChapterSix(List.of(
            new Source("M1-1", "发行人2023年度经审计财务报告.pdf", "第 1 页", "审计意见：2023年"),
            new Source("M2-1", "发行人2024年度经审计财务报告.pdf", "第 1 页", "审计意见：2024年"),
            new Source("M1-2", "发行人2023年度经审计财务报告.pdf", "第 2 页（OCR）",
                "2023年12月31日\n企业合并及合并财务报表\n子企业情况")), "");
        var chapter = finance.prepare(documents.scopedChapters(template, "chapter-6").get(0));
        assertTrue(chapter.blocks().stream().anyMatch(b -> b.text().contains("表6-1：截至2023年末")));
        assertTrue(chapter.blocks().stream().anyMatch(b -> b.text().contains("表6-2：发行人2024年度")));
        assertTrue(chapter.blocks().stream().anyMatch(b -> b.text().contains("表6-3：截至2024年末")));
        var tables = chapter.blocks().stream().filter(Block::table).toList();
        assertEquals(3, tables.size());
        assertTrue(tables.get(0).note().contains("识别待核"));
        assertTrue(tables.get(2).note().contains("缺底稿"));
        assertTrue(tables.stream().flatMap(b -> b.rows().stream()).noneMatch(row -> row.contains("货币资金")));
        assertDoesNotThrow(() -> documents.exportTemplate(template, List.of(), List.of(chapter)));
    }

    @Test
    void authenticationFailureStopsBeforeReturningAnyTemplateAsDraft() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] body = "{\"error\":{\"message\":\"test credential rejected\"}}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(401, body.length);
            try (var output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        server.start();
        var factory = new ChatServiceFactory() {
            @Override
            public AbstractChatService getOriginalService(String category) {
                return new DeepseekServiceImpl();
            }
        };
        var model = new ChatModelVo();
        model.setApiKey("test");
        model.setProviderCode("deepseek");
        model.setModelName("deepseek-chat");
        model.setApiHost("http://127.0.0.1:" + server.getAddress().getPort());
        var chapter = new Chapter("skill-chapter-6", "第六章 发行人主要财务状况",
            List.of(new Block("p", "text", "2021年度财务数据。", null, false, "", List.of())), false, null);
        var writer = new ProspectusWriter(factory, null);
        try (var context = new GenericApplicationContext()) {
            context.registerBean(ObjectMapper.class);
            context.refresh();
            new SpringUtil().setApplicationContext(context);
            var failure = assertThrows(ProspectusWriter.DraftFailure.class, () -> writer.write("测试项目", "2024年度", chapter,
                1, model, List.of(), "测试规则", used -> {}, System.nanoTime() + Duration.ofSeconds(10).toNanos(),
                Set.of(), (done, total) -> {}));
            assertTrue(failure.getMessage().contains("模型认证失败"));
        } finally {
            server.stop(0);
        }
    }

    private void paragraph(XWPFDocument doc, String text) {
        doc.createParagraph().createRun().setText(text);
    }

    private void table(XWPFDocument doc, String... headings) {
        var table = doc.createTable(2, headings.length);
        var grid = table.getCTTbl().addNewTblGrid();
        for (int width : new int[]{5000, 2000, 2000}) grid.addNewGridCol().setW(java.math.BigInteger.valueOf(width));
        for (int i = 0; i < headings.length; i++) table.getRow(0).getCell(i).setText(headings[i]);
        table.getRow(1).getCell(0).setText("货币资金");
        table.getRow(1).getCell(1).setText("300");
        table.getRow(1).getCell(2).setText("200");
    }
}
