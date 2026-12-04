package org.ruoyi.service.prospectus;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import static org.ruoyi.service.prospectus.ProspectusContent.*;

final class ProspectusChapterSix {
    private static final Pattern ANNUAL = Pattern.compile("(20\\d{2})\\s*(?:年\\s*)?年度(?:报告|[^\\n]{0,24}(?:审计|年报))");
    private static final Pattern INTERIM = Pattern.compile("(20\\d{2})\\s*年\\s*(一季度|第一季度|半年度|半年|上半年|三季度|第三季度|[369]月)");
    private static final Pattern YEAR = Pattern.compile("(?<!\\d)20\\d{2}(?!\\d)");
    private static final Pattern SCOPE_CAPTION = Pattern.compile("^表\\s*6[-－]([1-3])\\s*[：:]");
    private static final Pattern CAPTION = Pattern.compile("^表\\s*6[-－](\\d+)\\s*[：:]");
    private static final Set<Integer> COMPOSITION = Set.of(10, 11, 12, 21, 30, 31, 38, 42);
    private static final Set<Integer> REUSED_ANALYSIS = Set.of(13, 32, 46, 47);
    private static final String DETAIL_NOTE = "本期明细取数";
    private static final Pattern DATED_HEADER = Pattern.compile("(?:截至)?20\\d{2}年(?:\\d{1,2}月\\d{1,2}日|末|度)?(?:发生额|担保金额)?");
    private static final String SCOPE_NOTE = "合并范围核对";
    private static final String PENDING = "待补充";
    private final List<Integer> years;
    private final YearMonth interim;
    private final String issuePeriod;
    private final ProspectusMainStatements statements;
    private final ProspectusFinancialDisclosures disclosures;
    private final List<Source> evidence;

    ProspectusChapterSix(List<Source> sources, String issuePeriod) {
        evidence = sources;
        Map<Integer, Boolean> audited = new TreeMap<>();
        List<YearMonth> interimPeriods = new ArrayList<>();
        for (Source source : sources) {
            var annual = ANNUAL.matcher(source.fileName());
            var latest = INTERIM.matcher(source.fileName());
            String page = source.text().replaceAll("\\s+", "");
            if (annual.find() && (page.contains("审计意见") && (source.fileName().contains("审计")
                || page.contains("我们认为") || page.contains("审计意见类型"))
                || page.contains("审计了"))
                && page.contains(annual.group(1) + "年")) {
                audited.put(Integer.parseInt(annual.group(1)), true);
            } else if (latest.find() && source.fileName().matches(".*(?:财务报[表告]|资产负债表).*")) {
                int year = Integer.parseInt(latest.group(1));
                int month = switch (latest.group(2)) {
                    case "一季度", "第一季度", "3月" -> 3;
                    case "三季度", "第三季度", "9月" -> 9;
                    default -> 6;
                };
                YearMonth end = YearMonth.of(year, month);
                if (page.contains(endDate(end)) && (page.contains("资产负债表") || page.contains("资产总计"))) {
                    interimPeriods.add(end);
                }
            }
        }
        years = audited.keySet().stream().sorted(Comparator.reverseOrder()).limit(2).toList();
        interim = interimPeriods.stream().filter(value -> years.isEmpty() || value.getYear() > years.get(0))
            .max(Comparator.naturalOrder()).orElse(null);
        this.issuePeriod = issuePeriod;
        statements = new ProspectusMainStatements(sources, years, interim);
        disclosures = new ProspectusFinancialDisclosures(sources, years);
    }

    static int reportYear(String fileName) {
        var report = ANNUAL.matcher(fileName);
        return report.find() ? Integer.parseInt(report.group(1)) : 0;
    }

    String period() {
        if (years.isEmpty()) {
            throw new ProspectusWriter.DraftFailure("第六章未识别到可核实的审计报告期，请检查年度审计报告及其解析文本");
        }
        return "财务披露以本期底稿为限：经审计年度为" + String.join("、", years.stream().sorted().map(y -> y + "年度").toList())
            + "；" + (interim == null ? "未识别到更新的中期报表" : "最近一期为" + span(interim)
                + "，期末为" + endDate(interim) + "，中期数据不按经审计年度列示")
            + "。上期模板的报告期无效。"
            + (issuePeriod != null && YEAR.matcher(issuePeriod).find() ? "项目登记的报告期或发行期（仅供区分发行时间）：" + issuePeriod : "");
    }

    List<ProspectusMainStatements.Fact> facts() {
        return statements.facts();
    }

    List<Block> standalone(String id) {
        List<Block> blocks = new ArrayList<>();
        blocks.add(new Block(id + "-1", "heading", "一、发行人财务报告及审计意见", null, false, "", List.of()));
        if (years.isEmpty()) {
            blocks.add(new Block(id + "-2", "text", "待补充", null, true, "未识别到可核实的审计报告期", List.of()));
            return blocks;
        }
        blocks.add(new Block(id + "-2", "text", period().split("。上期模板")[0] + "。", null, false, "", List.of()));
        List<String> titles = List.of(ProspectusFinancialDisclosures.AUDIT, ProspectusFinancialDisclosures.BASIS,
            ProspectusFinancialDisclosures.POLICY);
        for (int index = 0; index < titles.size(); index++) {
            String key = id + "-report-" + index;
            String title = titles.get(index);
            blocks.add(new Block(key + "-title", "heading", "（" + "一二三".charAt(index) + "）" + title,
                null, false, "", List.of(), 2));
            blocks.add(disclosures.write(new Block(key, "text", "", null, false, "", List.of()), title));
        }
        blocks.add(new Block(id + "-3", "heading", "二、发行人历史财务数据", null, false, "", List.of()));
        var facts = statements.facts();
        for (int number = 4; number <= 9; number++) {
            int table = number;
            boolean closing = table == 4 || table == 7;
            List<String> labels = facts.stream().filter(f -> f.table() == table).map(ProspectusMainStatements.Fact::item)
                .distinct().toList();
            String title = (table < 7 ? "合并" : "母公司") + switch ((table - 4) % 3) {
                case 0 -> "资产负债表";
                case 1 -> "利润表";
                default -> "现金流量表";
            };
            blocks.add(new Block(id + "-title-" + table, "heading", title + "（单位：万元）", null, false, "", List.of(), 2));
            if (labels.isEmpty()) {
                blocks.add(new Block(id + "-table-" + table, "text", "待补充", null, true,
                    "需要可核实的" + title, List.of()));
                continue;
            }
            List<String> header = new ArrayList<>(List.of("项目"));
            if (interim != null) header.add(closing ? endDate(interim) : span(interim));
            years.forEach(year -> header.add(year + (closing ? "年12月31日" : "年度")));
            List<List<String>> rows = new ArrayList<>();
            rows.add(header);
            for (String label : labels) {
                var row = new ArrayList<>(List.of(label));
                for (int i = 1; i < header.size(); i++) row.add(PENDING);
                rows.add(row);
            }
            blocks.add(statements.fill(new Block(id + "-table-" + table, "table", "", rows, false, "", List.of()),
                table, years, interim));
        }
        return blocks;
    }

    Chapter prepare(Chapter chapter) {
        List<Block> blocks = new ArrayList<>();
        List<String> omitted = new ArrayList<>();
        int financialTable = 0;
        var source = chapter.blocks();
        int earliest = years.get(years.size() - 1);
        int latest = years.get(0);
        var opening = ProspectusConsolidation.read(evidence, earliest);
        var closing = earliest == latest ? opening : ProspectusConsolidation.read(evidence, latest);
        var templateYears = source.stream().filter(b -> b.text().matches("^表\\s*6[-－]1[45]\\s*[：:].*"))
            .map(b -> YEAR.matcher(b.text()))
            .filter(java.util.regex.Matcher::find).map(java.util.regex.Matcher::group).distinct()
            .filter(year -> years.stream().noneMatch(y -> year.equals(y.toString()))).toList();
        int scopeTable = 0;
        boolean scopeSection = false;
        boolean financialDetails = false;
        for (int i = 0; i < source.size(); i++) {
            Block block = source.get(i);
            if (block.heading() && i + 1 < source.size() && !source.get(i + 1).heading() && !source.get(i + 1).table()) {
                String title = block.text().contains(ProspectusFinancialDisclosures.AUDIT) ? ProspectusFinancialDisclosures.AUDIT
                    : block.text().contains(ProspectusFinancialDisclosures.BASIS) ? ProspectusFinancialDisclosures.BASIS : "";
                if (!title.isEmpty()) {
                    blocks.add(block);
                    blocks.add(disclosures.write(source.get(++i), title));
                    continue;
                }
            }
            if (block.heading() && block.text().contains("会计政策") && block.text().contains("会计估计")) {
                blocks.add(block);
                int end = i + 1;
                while (end < source.size() && !(source.get(end).heading()
                    && (source.get(end).text().contains("合并") && source.get(end).text().contains("范围")
                        || source.get(end).text().contains("历史财务数据")))) end++;
                var policy = source.subList(i + 1, end);
                if (isHistoricalTransition(policy)) {
                    blocks.add(disclosures.write(policy.get(0), ProspectusFinancialDisclosures.POLICY));
                    policy.stream().skip(1).map(Block::id).forEach(omitted::add);
                    i = end - 1;
                }
                continue;
            }
            if (block.heading() && block.text().contains("合并范围变化情况")) scopeSection = true;
            if (block.text().startsWith("二、发行人历史财务数据")) scopeSection = false;
            var scopeCaption = SCOPE_CAPTION.matcher(block.text());
            if (scopeSection && scopeCaption.find()) {
                scopeTable = Integer.parseInt(scopeCaption.group(1));
                String title = switch (scopeTable) {
                    case 1 -> "截至" + earliest + "年末发行人合并范围";
                    case 2 -> "发行人" + latest + "年度合并报表范围变化情况";
                    default -> "截至" + latest + "年末发行人合并范围";
                };
                blocks.add(text(block, "表6-" + scopeTable + "：" + title));
                continue;
            }
            if (scopeSection && scopeTable != 0 && block.table()) {
                blocks.add(scopeTable == 2 ? scopeChanges(block, earliest, latest, opening, closing)
                    : scopeRoster(block, scopeTable == 1 ? opening : closing));
                scopeTable = 0;
                continue;
            }
            if (scopeSection && scopeTable != 0 && block.text().startsWith("单位") && scopeTable != 2) {
                blocks.add(text(block, "单位：万元、%，外币金额另注"));
                continue;
            }
            if (scopeSection && YEAR.matcher(block.text()).find()) {
                if (block.text().contains("年度合并范围")) {
                    String label = block.text().contains("（1）") ? "（1）" + earliest : "（2）" + latest;
                    blocks.add(scopeText(block, label + "年度合并范围", false, "", List.of()));
                } else if (block.text().contains("合并范围")) {
                    boolean initial = blocks.stream().noneMatch(b -> b.text().startsWith("表6-1："));
                    var roster = initial ? opening : closing;
                    int year = initial ? earliest : latest;
                    String description = roster.verified() ? year + "年末，审计附注的子企业情况表列示"
                        + roster.rows().size() + "家子企业。" : year + "年末，合并范围详见下表核对说明。";
                    blocks.add(scopeText(block, description, !roster.verified(), scopeStatus(roster), roster.references()));
                } else {
                    blocks.add(block);
                }
                continue;
            }
            var caption = CAPTION.matcher(block.text());
            if (caption.find()) {
                financialTable = Integer.parseInt(caption.group(1));
                financialDetails |= financialTable >= 13;
                if (financialTable >= 4 && financialTable <= 9) {
                    blocks.add(text(block, block.text().replace("近两年末", "各报告期末").replace("近两年", "报告期内")));
                } else if (detailTable(financialTable)) {
                    String title = block.text();
                    int year = financialTable == 15 ? earliest : latest;
                    if (financialTable == 15 && years.size() < 2) {
                        title = "表6-15：前一经审计年度发行人应收账款前五大明细";
                    } else if (financialTable == 22 || financialTable == 23) {
                        String yearsLabel = years.size() == 1 ? latest + "年末" : "各经审计年度末";
                        title = DATED_HEADER.matcher(title).replaceAll(yearsLabel);
                    } else {
                        title = DATED_HEADER.matcher(title).replaceAll(match -> match.group().replaceFirst("20\\d{2}", Integer.toString(year)));
                    }
                    blocks.add(detailBlock(block, title, null, false, "", List.of()));
                } else {
                    blocks.add(block);
                }
            } else if (block.table() && financialTable != 0) {
                if (financialTable >= 4 && financialTable <= 9) {
                    Block prepared = statement(block, financialTable == 4 || financialTable == 7, interim);
                    blocks.add(prepared == block ? block : statements.fill(prepared, financialTable, years, interim));
                } else if (COMPOSITION.contains(financialTable)) {
                    blocks.add(statements.composition(block, financialTable, years));
                } else if (REUSED_ANALYSIS.contains(financialTable)) {
                    Block prepared = statement(block, financialTable == 13 || financialTable == 32, null);
                    blocks.add(prepared == block ? block : statements.fill(prepared, financialTable, years, null));
                } else if (detailTable(financialTable)) {
                    blocks.add(currentDetail(block, financialTable, earliest, latest));
                } else {
                    blocks.add(block);
                }
                financialTable = 0;
            } else if (financialDetails && !block.heading() && !block.table() && templateYears.stream()
                .anyMatch(year -> block.text().matches("(?s).*(?<!\\d)" + year + "\\s*(?:年|末).*"))) {
                omitted.add(block.id());
            } else {
                blocks.add(block);
            }
        }
        return new Chapter(chapter.id(), chapter.title(), List.copyOf(blocks), false, chapter.sourceRevision(), omitted);
    }

    static boolean structured(Block block) {
        return block.note() != null && (block.note().startsWith("主表按报表")
            || block.note().startsWith(SCOPE_NOTE) || block.note().startsWith("财务分析按主表")
            || block.note().startsWith(ProspectusFinancialDisclosures.NOTE) || detailResult(block));
    }

    static boolean detailResult(Block block) {
        return block.note() != null && block.note().startsWith(DETAIL_NOTE);
    }

    private static boolean detailTable(int number) {
        return number >= 14 && number <= 65 && !COMPOSITION.contains(number) && !REUSED_ANALYSIS.contains(number);
    }

    private Block currentDetail(Block original, int number, int earliest, int latest) {
        var template = original.rows();
        if (template.isEmpty()) return original;
        if (number == 37 && template.get(0).size() == 2 && template.size() == ProspectusMainStatements.CURRENT_MATURITY_ITEMS.size() + 1) {
            List<List<String>> rows = new ArrayList<>();
            rows.add(List.of("项目", latest + "年末"));
            ProspectusMainStatements.CURRENT_MATURITY_ITEMS.forEach(item -> rows.add(List.of(item, PENDING)));
            return statements.fill(detailBlock(original, "", rows, false, "", List.of()), 37, List.of(latest), null);
        }
        int headerStart = number == 63 && template.size() > 1 && template.get(0).size() == 1 ? 1 : 0;
        var header = template.get(headerStart);
        var dated = header.stream().filter(c -> DATED_HEADER.matcher(c.replaceAll("\\s+", "")).matches()).toList();
        List<List<String>> rows = new ArrayList<>();
        rows.add(header.stream().map(c -> {
            String trimmed = c.replaceAll("\\s+", "");
            if (!DATED_HEADER.matcher(trimmed).matches()) return c;
            if (number == 44 && dated.size() == 2) return dated.get(0).equals(c) ? "期初余额" : "期末余额";
            if (dated.size() == 2 && dated.get(1).equals(c) && years.size() < 2) return "上期（待核）";
            int target = dated.size() == 2 && dated.get(1).equals(c) ? earliest : latest;
            return c.replaceFirst("20\\d{2}", Integer.toString(target));
        }).toList());
        if (header.size() > 1 && template.size() > headerStart + 1 && template.get(headerStart + 1).size() >= header.size()
            && template.get(headerStart + 1).get(0).isBlank() && template.get(headerStart + 1).stream().skip(1)
            .allMatch(c -> Set.of("", "金额", "跌价准备", "账面价值", "持股比例", "占比", "比例").contains(c.strip()))) {
            rows.add(List.copyOf(template.get(headerStart + 1)));
        }
        if (number == 14 || number == 15) {
            int year = number == 14 ? latest : earliest;
            if (number == 15 && years.size() < 2) return detailBlock(original, "", rows, true,
                "待补前一经审计年度的合并应收账款前五名。", List.of());
            var result = ProspectusReceivableDetails.read(evidence, year);
            if (header.size() == 6 && !result.rows().isEmpty()) {
                rows.addAll(result.rows());
                return detailBlock(original, "", rows, true,
                    "已取" + year + "年末合并应收账款前五名、账面余额及占比。关联关系、账龄和欠款性质需同期间明细底稿。",
                    result.sources());
            }
            return detailBlock(original, "", rows, true,
                "待核查" + year + "年末审计附注的合并应收账款前五名。需完整可核实的名单、金额、比例及补充字段。", List.of());
        }
        String note = switch (number) {
            case 16 -> "需要" + latest + "年末非经营性其他应收款的分类前五名。";
            case 18, 19, 20 -> "需要按报告期和项目列示的存货明细或开发成本台账。";
            case 37, 55, 56, 57, 61, 63, 64, 65 -> "专项台账须按报表期、字段、币种及合并口径核对后回填。";
            case 58 -> "需要与披露时点一致的存续债券台账及兑付状态。";
            default -> "须按本期财报附注或专项底稿核对科目、期间和口径。";
        };
        return detailBlock(original, "", rows, true, note, List.of());
    }

    private static Block detailBlock(Block original, String text, List<List<String>> rows, boolean missing,
                                     String detail, List<String> references) {
        return new Block(original.id(), original.kind(), text, rows, missing, DETAIL_NOTE + (detail.isBlank() ? "" : "：" + detail),
            references, original.outlineLevel());
    }

    static boolean scopeResult(Block block) {
        return block.note() != null && block.note().startsWith(SCOPE_NOTE);
    }

    private static Block scopeRoster(Block original, ProspectusConsolidation.Roster roster) {
        var rows = new ArrayList<List<String>>();
        rows.add(List.of("序号", "企业名称", "级次", "企业类型", "实收资本", "持股比例（认缴）"));
        if (roster.verified()) rows.addAll(roster.rows());
        else rows.add(List.of("", "待核对原附注", "", "", "", ""));
        boolean pending = !roster.verified() || roster.rows().stream().anyMatch(row -> row.contains(PENDING));
        return new Block(original.id(), original.kind(), "", rows, pending,
            SCOPE_NOTE + "：" + scopeStatus(roster), roster.references(), original.outlineLevel());
    }

    private static String scopeStatus(ProspectusConsolidation.Roster roster) {
        if (roster.verified()) return "取自同年度子企业情况表。资本采用附注实收资本口径，持股采用认缴比例。";
        return roster.references().isEmpty() ? "缺底稿：需要同期间的合并范围附注或正式子企业清单。"
            : "识别待核：已找到同期间子企业情况附注，需核对原件的名称及字段。";
    }

    private static Block scopeChanges(Block original, int earliest, int latest, ProspectusConsolidation.Roster opening,
                                      ProspectusConsolidation.Roster closing) {
        var rows = new ArrayList<List<String>>();
        rows.add(List.of("序号", "公司名称", "增加或减少", "原因"));
        rows.add(List.of("", "待核对" + latest + "年度变动附注", "", ""));
        var refs = java.util.stream.Stream.concat(opening.references().stream(), closing.references().stream())
            .distinct().toList();
        String reason = earliest == latest ? "缺可比期：需要上年末合并范围及当年变动附注。"
            : opening.verified() && closing.verified() ? "已定位两期子企业清单。需按当年变动附注确认是否新增或退出、变动日期及原因。"
            : "需核对两期子企业名单及当年变动附注，才能确认新增、退出及其原因。";
        return new Block(original.id(), original.kind(), "", rows, true, SCOPE_NOTE + "：" + reason,
            refs, original.outlineLevel());
    }

    private static Block scopeText(Block original, String content, boolean missing, String note, List<String> refs) {
        return new Block(original.id(), original.kind(), content, null, missing, SCOPE_NOTE + "：" + note,
            refs, original.outlineLevel());
    }

    private boolean isHistoricalTransition(List<Block> policy) {
        if (policy.isEmpty() || policy.get(0).table()) return false;
        boolean transition = policy.stream().anyMatch(b -> b.text().contains("首次执行日前后")
            && b.text().contains("分类和计量"));
        if (!transition) return false;
        return policy.stream().filter(Block::table).flatMap(b -> b.rows().stream().limit(2))
            .flatMap(List::stream).map(YEAR::matcher).filter(java.util.regex.Matcher::find)
            .mapToInt(match -> Integer.parseInt(match.group())).max()
            .stream().anyMatch(latest -> latest < years.get(years.size() - 1));
    }

    private Block statement(Block block, boolean closingDate, YearMonth interim) {
        var original = block.rows();
        if (original.isEmpty() || original.get(0).size() != 3
            || original.stream().anyMatch(row -> row.size() != 3)) return block;
        var header = new ArrayList<String>();
        header.add(original.get(0).get(0));
        if (interim != null) header.add(closingDate ? endDate(interim) : span(interim));
        years.forEach(year -> header.add(year + (closingDate ? "年12月31日" : "年度")));
        while (header.size() < original.get(0).size()) header.add("期间待确认");
        List<List<String>> rows = new ArrayList<>();
        rows.add(header);
        for (var row : original.subList(1, original.size())) {
            String[] values = new String[header.size()];
            Arrays.fill(values, row.subList(1, row.size()).stream().allMatch(String::isBlank) ? "" : PENDING);
            values[0] = row.get(0);
            rows.add(List.of(values));
        }
        return new Block(block.id(), block.kind(), "", rows, false, "", List.of(), block.outlineLevel());
    }

    private static Block text(Block original, String content) {
        return new Block(original.id(), original.kind(), content, null, false, "", List.of(), original.outlineLevel());
    }

    private static String span(YearMonth end) {
        return end.getYear() + "年1—" + end.getMonthValue() + "月";
    }

    private static String endDate(YearMonth end) {
        return end.getYear() + "年" + end.getMonthValue() + "月" + end.lengthOfMonth() + "日";
    }
}
