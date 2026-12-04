package org.ruoyi.service.prospectus;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import static org.ruoyi.service.prospectus.ProspectusContent.*;

final class ProspectusAudit {
    static final String MARK = "【缺少对应数据来源】";
    static final String HISTORICAL = "【历史资料】";
    private static final Pattern YEAR = Pattern.compile("(20\\d{2})年度经审计");
    private static final Pattern NUMBER = Pattern.compile("大信审字\\s*[\\[〔（(](20\\d{2})[\\]〕）)]\\s*第\\s*([0-9]+[-－][0-9]+)\\s*号");
    private static final Pattern OLD = Pattern.compile("202[01]\\s*(?:年|[./-]\\d)");
    private static final Pattern FINANCIAL_TABLE = Pattern.compile("^表6-(?:[4-9]|[1-4][0-9]|5[0-2])[：:]");
    private static final Pattern TEMPLATE_PERIOD = Pattern.compile("(?<!\\d)2019(?=\\s*年)|(?<!\\d)202[01](?=\\s*年)");
    private final Map<Integer, List<Source>> reports = new TreeMap<>();
    private final ProspectusStatements statements;
    private final Source revenueSource;
    private final ProspectusRenewal.Amounts revenue;

    ProspectusStatements.Cell equity(int year) {
        return statements.get(4, year, "所有者权益合计");
    }

    List<Source> subsidiarySources(int year) {
        return reports.getOrDefault(year, List.of()).stream()
            .filter(s -> s.text().contains("企业名称") && s.text().contains("表决权") && s.text().contains("投资额"))
            .toList();
    }

    ProspectusAudit(List<Source> evidence, Source revenueSource, ProspectusRenewal.Amounts revenue) {
        this.revenueSource = revenueSource;
        this.revenue = revenue;
        for (Source source : evidence) {
            var year = YEAR.matcher(source.fileName());
            if (year.find()) reports.computeIfAbsent(Integer.parseInt(year.group(1)), key -> new ArrayList<>()).add(source);
        }
        statements = new ProspectusStatements(reports);
    }

    List<Block> apply(List<Block> original, List<Block> written) {
        List<Integer> years = reports.keySet().stream().toList();
        if (years.size() > 2) years = years.subList(years.size() - 2, years.size());
        String period = years.isEmpty() ? "本期" : String.join("、", years.stream().map(y -> y + "年度").toList());
        List<Block> result = new ArrayList<>(written);
        Map<String, Block> originals = new java.util.HashMap<>();
        original.forEach(block -> originals.put(block.id(), block));
        int latest = years.isEmpty() ? 0 : years.get(years.size() - 1);
        Source cashSource = reports.getOrDefault(latest, List.of()).stream()
            .filter(s -> s.text().contains("库存现金") && s.text().contains("其他货币资金")
                && s.text().contains("银行存款") && s.text().contains("合并财务报表重要项目注释"))
            .findFirst().orElse(null);
        List<List<String>> cash = cashSource == null ? List.of() : cashRows(cashSource, latest);
        List<Source> subsidiaries = subsidiarySources(latest);
        List<List<String>> scopeRows = subsidiaryRows(subsidiaries);
        List<String> scopeRefs = subsidiaries.stream().map(ProspectusAudit::reference).toList();
        boolean latestScopeTable = false;
        boolean cashTable = false;
        boolean legacyPolicy = false;
        boolean scope = false;
        boolean legacyDetails = false;
        boolean financialTable = false;
        int mainTable = 0;
        String disclosure = "";
        for (int i = 0; i < written.size(); i++) {
            Block current = written.get(i);
            Block base = originals.get(current.id());
            String text = base.text();
            if (text.startsWith("表6-")) {
                financialTable = FINANCIAL_TABLE.matcher(text).find();
                mainTable = ProspectusStatements.tableNumber(text);
            }
            boolean updateTable = financialTable && base.table();
            if (base.table()) financialTable = false;
            if (text.startsWith("（2）会计估计变更情况")) disclosure = "会计估计变更事项";
            if (text.startsWith("（3）会计差错更正情况")) disclosure = "前期重大事项调整事项";
            if (text.contains("会计政策变更情况") && text.startsWith("（1）")) legacyPolicy = true;
            if (text.startsWith("（2）会计估计变更情况")) {
                legacyPolicy = false;
                legacyDetails = false;
            }
            if (text.contains("发行人合并范围变化情况")) scope = true;
            if (text.startsWith("二、发行人历史财务数据")) scope = false;
            if (!cash.isEmpty() && text.startsWith("表6-13：")) cashTable = true;
            if (!scopeRows.isEmpty() && text.startsWith("表6-3：")) latestScopeTable = true;
            if (financialTable && FINANCIAL_TABLE.matcher(text).find() && years.size() == 2) {
                String caption = text.startsWith("表6-52") ? text.replace("近两年末", "近两年") : text;
                result.set(i, paragraph(base, reportPeriod(caption, years)
                    .replace("近两年及末", "近两年末")
                    .replace("近两年", years.get(0) + "、" + years.get(1) + "年"), List.of()));
            } else if (text.startsWith("除非经特别说明，以下财务数据均引自") && years.size() == 2) {
                var references = years.stream().map(year -> reference(reports.get(year).get(0))).toList();
                result.set(i, paragraph(base, "本节财务披露的报告期为" + period
                    + "，按合并及母公司口径分别列示。资产负债表以各年度年末为基准，利润表和现金流量表按各会计年度列示。"
                    + "各表已填数据以对应审计财务报告及附注为依据，待补充字段见表内标记。", references));
            } else if (latestScopeTable && base.table()) {
                latestScopeTable = false;
                result.set(i, new Block(base.id(), base.kind(), "", scopeRows, false, "", scopeRefs, base.outlineLevel()));
            } else if (!scopeRows.isEmpty() && text.startsWith("表6-3：")) {
                result.set(i, paragraph(base, "表6-3：截至" + latest + "年末发行人合并范围（审计附注列示的子企业）", scopeRefs));
            } else if (cashTable && base.table()) {
                cashTable = false;
                result.set(i, new Block(base.id(), base.kind(), "", cash, false, "", List.of(reference(cashSource)), base.outlineLevel()));
            } else if (updateTable && years.size() == 2) {
                Block updated = statement(base, current, years);
                result.set(i, mainTable == 0 ? updated
                    : fillMainStatement(updated, mainTable, years, cash, cashSource));
                mainTable = 0;
            } else if (!cash.isEmpty() && text.startsWith("近两年末，货币资金分别为")) {
                var total = cash.get(cash.size() - 1);
                var restricted = cash.get(3);
                var priorCash = new java.math.BigDecimal(total.get(2).replace(",", ""));
                var change = new java.math.BigDecimal(total.get(1).replace(",", "")).subtract(priorCash);
                String trend = change.signum() == 0 ? "持平" : (change.signum() > 0 ? "增加" : "减少")
                    + change.abs().toPlainString() + "万元，变动幅度为"
                    + change.abs().movePointRight(2).divide(priorCash, 2, java.math.RoundingMode.HALF_UP) + "%";
                result.set(i, paragraph(base, (latest - 1) + "年末和" + latest + "年末，发行人货币资金分别为"
                    + total.get(2) + "万元及" + total.get(1) + "万元。" + latest + "年末较上年末" + trend
                    + "。其他货币资金分别为" + restricted.get(2) + "万元及" + restricted.get(1) + "万元。",
                    List.of(reference(cashSource))));
            } else if (text.startsWith("①执行新金融工具准则")) {
                legacyDetails = true;
                result.set(i, paragraph(base, HISTORICAL + "以下为原模板 2020–2021 年首次执行准则及其影响，仅供历史核对。", List.of()));
            } else if (legacyDetails) {
                result.set(i, base.table() ? flag(base, HISTORICAL + "原模板 2020–2021 年首次执行准则的数据。") : base);
            } else if (text.startsWith("发行人聘请") && text.contains("审计报告号")) {
                result.set(i, opinion(base, years, period));
            } else if (legacyPolicy && (text.startsWith("2020年度") || text.startsWith("2021年度")) && years.size() == 2) {
                result.set(i, policy(base, years.get(text.startsWith("2020") ? 0 : 1)));
            } else if (text.equals("无。") && !disclosure.isEmpty() && !legacyDetails) {
                var refs = new ArrayList<String>();
                var verified = new ArrayList<String>();
                String term = disclosure;
                for (int year : years) {
                    reports.get(year).stream().filter(s -> s.text().replaceAll("\\s", "").contains("无" + term))
                        .findFirst().ifPresent(s -> {
                            refs.add(reference(s));
                            verified.add(year + "年度");
                        });
                }
                String content = verified.isEmpty() ? "" : String.join("、", verified) + "无" + term + "。";
                if (verified.size() < Math.max(1, years.size())) content += MARK + "其余报告期的对应附注待核对。";
                result.set(i, paragraph(base, content, refs));
                disclosure = "";
            } else if (scope && (base.table() || OLD.matcher(text).find())) {
                result.set(i, flag(base, MARK + period + "完整合并范围名单或变动台账待补充。以下资料沿用原模板历史口径。"));
            } else if (!base.heading() && (base.table() || hasOldPeriod(base) || text.contains("近两年") && text.matches("(?s).*\\d.*")) &&
                (current.sources().isEmpty() || current.missing() || hasOldPeriod(current))) {
                result.set(i, flag(base, MARK + period + "对应的可核对明细待补充，原模板数据仅供历史核对。"));
            }
        }
        return result;
    }

    private Block fillMainStatement(Block table, int number, List<Integer> years, List<List<String>> cash,
                                    Source cashSource) {
        var rows = new ArrayList<List<String>>();
        var refs = new java.util.LinkedHashSet<>(table.sources());
        rows.add(table.rows().get(0));
        for (List<String> row : table.rows().subList(1, table.rows().size())) {
            if (row.size() != 3 || row.get(0).endsWith("：") || row.get(0).endsWith(":")) {
                rows.add(row);
                continue;
            }
            var updated = new ArrayList<>(row);
            String label = ProspectusStatements.label(row.get(0));
            for (int column = 1; column <= 2; column++) {
                int year = years.get(2 - column);
                var cell = statements.get(number, year, label);
                if (number == 5 && revenue != null && years.get(0) == 2023 && years.get(1) == 2024
                    && (label.equals("营业收入") || label.equals("营业成本"))) {
                    var amount = label.equals("营业收入") ? revenue.income(column == 1) : revenue.cost(column == 1);
                    cell = new ProspectusStatements.Cell(amount, reference(revenueSource) + " · 营业收入、营业成本附注 · " + year);
                }
                if (number == 4 && label.equals("货币资金") && !cash.isEmpty() && years.get(1) - years.get(0) == 1) {
                    updated.set(column, cash.get(cash.size() - 1).get(column));
                    refs.add(reference(cashSource) + " · 货币资金附注 · " + year);
                } else if (cell != null) {
                    updated.set(column, cell.inWan());
                    refs.add(cell.reference());
                }
            }
            rows.add(updated);
        }
        boolean missing = rows.stream().anyMatch(row -> row.contains("待补充"));
        return new Block(table.id(), table.kind(), "", rows, missing, missing ? table.note() : "",
            List.copyOf(refs), table.outlineLevel());
    }

    private String reportPeriod(String text, List<Integer> years) {
        return TEMPLATE_PERIOD.matcher(text).replaceAll(match -> Integer.toString(switch (match.group()) {
            case "2021" -> years.get(1);
            case "2020" -> years.get(0);
            default -> years.get(0) - 1;
        }));
    }

    private Block statement(Block base, Block current, List<Integer> years) {
        if (base.rows().isEmpty()) return current;
        var originalHeader = base.rows().get(0);
        var header = originalHeader.stream().map(cell -> reportPeriod(cell, years)).toList();
        boolean datedHeader = !header.equals(originalHeader);
        var currentHeader = current.rows().isEmpty() ? List.<String>of() : current.rows().get(0);
        boolean currentPeriod = datedHeader && !current.sources().isEmpty()
            && current.rows().size() == base.rows().size() && currentHeader.size() == header.size();
        for (int i = 0; currentPeriod && i < header.size(); i++) {
            if (!header.get(i).equals(originalHeader.get(i))) {
                currentPeriod = sameHeaderPeriod(header.get(i), currentHeader.get(i));
            }
        }
        List<List<String>> rows = new ArrayList<>();
        rows.add(header);
        for (int i = 1; i < base.rows().size(); i++) {
            List<String> old = base.rows().get(i);
            // Grouped year headers have a second row with an empty label and textual subcolumns.
            if (i == 1 && datedHeader && !old.isEmpty() && old.get(0).isBlank()
                && old.stream().skip(1).allMatch(value -> value.matches("[\\p{IsHan}、/（）%\\s]+"))) {
                rows.add(old);
                continue;
            }
            List<String> row = new ArrayList<>(old.size());
            for (int column = 0; column < old.size(); column++) {
                if (datedHeader && column == 0) {
                    row.add(old.get(column));
                    continue;
                }
                String candidate = currentPeriod && current.rows().get(i).size() == old.size()
                    ? current.rows().get(i).get(column).strip() : "";
                if (!candidate.isEmpty() && !candidate.equals(old.get(column).strip()) && !OLD.matcher(candidate).find()) {
                    row.add(candidate);
                } else {
                    row.add(old.get(column).isBlank() ? "" : "待补充");
                }
            }
            rows.add(row);
        }
        boolean missing = rows.stream().anyMatch(row -> row.contains("待补充"));
        return new Block(base.id(), base.kind(), "", rows, missing,
            missing ? "表内标记项需核对对应报告期、报表行与列。" : "",
            currentPeriod ? current.sources() : List.of(), base.outlineLevel());
    }

    private boolean sameHeaderPeriod(String expected, String candidate) {
        return expected.replaceAll("\\s+", "").equals(candidate.replaceAll("\\s+", ""));
    }

    List<List<String>> subsidiaryRows(List<Source> sources) {
        List<List<String>> data = new ArrayList<>();
        data.add(List.of("序号", "企业名称", "级次", "企业类型", "实收资本", "认缴持股比例"));
        Pattern fields = Pattern.compile("^\\s*(\\d+)\\s+.*?(?:([\\d,]+\\.\\d{2})\\s+)?(\\d+\\.\\d{2})%\\s+\\d+\\.\\d{2}%\\s+\\d+\\.\\d{2}%");
        Pattern companyPart = Pattern.compile("^[\\p{IsHan}（）]+$");
        for (Source source : sources) {
            String nameStart = "";
            String capital = "";
            String ratio = "";
            int number = 0;
            int right = 0;
            for (String line : source.text().lines().toList()) {
                if (line.contains("企业名称")) continue;
                if (line.contains("企业类") && !line.contains("表决") && line.indexOf('级') > 6) {
                    right = line.indexOf('级');
                    continue;
                }
                if (right == 0) continue;
                if (line.strip().startsWith("注：") || line.contains("合并财务报表重要项目注释")) break;
                var match = fields.matcher(line);
                if (match.find()) {
                    number = Integer.parseInt(match.group(1));
                    capital = match.group(2) == null ? "" : match.group(2);
                    ratio = match.group(3);
                }
                String part = line.substring(0, Math.min(right, line.length())).strip().replaceFirst("^\\d+\\s*", "");
                if (part.startsWith("宁海")) nameStart = "";
                if (companyPart.matcher(part).matches()) nameStart += part;
                if (number != 0 && nameStart.startsWith("宁海") && nameStart.endsWith("公司")) {
                    if (number != data.size()) return List.of();
                    boolean overseas = nameStart.contains("香港");
                    if (overseas && capital.isBlank()) {
                        var amount = Pattern.compile("([\\d,]+\\.\\d{2})[（(]美").matcher(source.text());
                        if (amount.find()) capital = amount.group(1) + "（美元）";
                    }
                    if (capital.isBlank()) return List.of();
                    data.add(List.of(Integer.toString(number), nameStart, "二级",
                        overseas ? "境外子企业" : "境内非金融子企业", capital, ratio));
                    nameStart = "";
                    number = 0;
                }
            }
        }
        return data.size() > 1 && !sources.isEmpty() && sources.get(sources.size() - 1).text().contains("取得方式：")
            ? data : List.of();
    }

    private List<List<String>> cashRows(Source source, int year) {
        Pattern amounts = Pattern.compile("[\\d,]+\\.\\d{2}");
        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of("货币资金", year + "年末", (year - 1) + "年末"));
        java.math.BigDecimal latest = java.math.BigDecimal.ZERO;
        java.math.BigDecimal prior = java.math.BigDecimal.ZERO;
        for (String label : List.of("库存现金", "银行存款", "其他货币资金")) {
            var line = source.text().lines().map(String::strip).filter(s -> s.startsWith(label)).findFirst().orElse("");
            var matcher = amounts.matcher(line);
            if (!matcher.find()) return List.of();
            var current = new java.math.BigDecimal(matcher.group().replace(",", ""));
            if (!matcher.find()) return List.of();
            var previous = new java.math.BigDecimal(matcher.group().replace(",", ""));
            latest = latest.add(current);
            prior = prior.add(previous);
            rows.add(List.of(label.equals("库存现金") ? "现金" : label, inWan(current), inWan(previous)));
        }
        rows.add(List.of("合计", inWan(latest), inWan(prior)));
        return rows;
    }

    private String inWan(java.math.BigDecimal amount) {
        return String.format(java.util.Locale.ROOT, "%,.2f", amount.movePointLeft(4)
            .setScale(2, java.math.RoundingMode.HALF_UP));
    }

    private Block opinion(Block base, List<Integer> years, String period) {
        List<String> refs = new ArrayList<>();
        List<String> numbers = new ArrayList<>();
        for (int year : years) {
            for (Source source : reports.get(year)) {
                String text = source.text().replaceAll("\\s", "");
                var number = NUMBER.matcher(text);
                if (text.contains("一、审计意见") && text.contains("我们认为") &&
                    (text.contains("公允反映") || text.contains("公人允反映")) && number.find()) {
                    numbers.add(year + "年度大信审字〔" + number.group(1) + "〕第" + number.group(2) + "号");
                    refs.add(reference(source));
                    break;
                }
            }
        }
        if (numbers.isEmpty()) return flag(base, MARK + period + "审计意见及报告号待核对。");
        String text = "发行人聘请大信会计师事务所（特殊普通合伙）审计合并及母公司财务报表，并出具无保留意见的审计报告。"
            + "已核实的报告号为：" + String.join("、", numbers) + "。";
        if (numbers.size() < years.size()) text += MARK + "其余年度审计意见及报告号待核对。";
        return paragraph(base, text, refs);
    }

    private Block policy(Block base, int year) {
        for (Source source : reports.get(year)) {
            String text = source.text().replaceAll("\\s", "");
            if (!text.contains("主要会计政策变更说明")) continue;
            if (text.contains("无会计政策变更事项")) {
                return paragraph(base, year + "年度无会计政策变更事项。", List.of(reference(source)));
            }
            if (text.contains("企业会计准则解释第18号") && text.contains("未对合并资产负债表、利润表及母公司资产负债表、利润表产生影响")) {
                return paragraph(base, year + "年度执行《企业会计准则解释第18号》，涉及保证类质量保证金的会计处理。"
                    + "发行人执行该解释未对合并及母公司资产负债表、利润表产生影响。", List.of(reference(source)));
            }
        }
        return paragraph(base, year + "年度会计政策变更。" + MARK + "对应会计政策附注待核对。", List.of());
    }

    private static boolean hasOldPeriod(Block block) {
        return block.table() ? block.rows().stream().flatMap(List::stream).anyMatch(cell -> OLD.matcher(cell).find())
            : OLD.matcher(block.text()).find();
    }

    private static String reference(Source source) {
        return source.fileName() + " · " + source.location();
    }

    private static Block flag(Block base, String note) {
        return new Block(base.id(), base.kind(), base.text(), base.rows(), true, note, List.of(), base.outlineLevel());
    }

    private static Block paragraph(Block base, String text, List<String> refs) {
        return new Block(base.id(), "text", text, null, false, "", refs, base.outlineLevel());
    }
}
