package org.ruoyi.service.prospectus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import static org.ruoyi.service.prospectus.ProspectusContent.*;

final class ProspectusRenewal {
    private static final String PENDING = "待补充";
    private static final Pattern OLD_YEAR = Pattern.compile("202[01](?=\\s*(?:年度?|[./-]12|$))");
    private static final Pattern NUMBER = Pattern.compile("-?\\d[\\d,]*\\.\\d{2}");
    private static final Pattern NUMERIC_CELL = Pattern.compile("[+−-]?\\d[\\d,.，%％年月日/ :：-]*");
    private static final Pattern REVENUE_RISK = Pattern.compile("^近两年[，,]发行人的?营业收入分别为");
    private final ProspectusProjects projects;
    private final ProspectusAudit audit;
    private final ProspectusRiskDisclosures risks;
    private final Source revenueSource;
    private final Map<String, Amounts> revenue;

    record Amounts(BigDecimal income, BigDecimal cost, BigDecimal priorIncome, BigDecimal priorCost) {
        BigDecimal income(boolean latest) { return latest ? income : priorIncome; }
        BigDecimal cost(boolean latest) { return latest ? cost : priorCost; }
    }

    ProspectusRenewal(List<Source> evidence) {
        projects = new ProspectusProjects(evidence);
        revenueSource = evidence.stream().filter(source -> source.fileName().contains("2024年度")
            && source.fileName().contains("审计") && source.text().contains("土地开发收入")
            && source.text().contains("拆迁安置房销售收入") && source.text().contains("主营业务小计")
            && source.text().contains("其他业务小计") && source.text().contains("营业收入、营业成本"))
            .findFirst().orElse(null);
        revenue = revenueSource == null ? Map.of() : revenueRows(revenueSource.text());
        audit = new ProspectusAudit(evidence, revenueSource, revenue.get("合计"));
        risks = new ProspectusRiskDisclosures(evidence, audit);
    }

    Chapter apply(Chapter template, Chapter written) {
        Map<String, Block> originals = new HashMap<>();
        template.blocks().forEach(block -> originals.put(block.id(), block));
        List<Block> blocks = new ArrayList<>();
        for (Block block : written.blocks()) {
            Block original = originals.get(block.id());
            if (block.table()) {
                blocks.add(template.title().startsWith("第一章") ? refreshDefinitions(original, block)
                    : refreshTable(template.title(), original, block));
            } else if ("封面".equals(template.title()) && !block.heading()) {
                blocks.add(refreshCover(original, block));
            } else if (REVENUE_RISK.matcher(original.text()).find()
                && original.text().contains("土地开发") && original.text().contains("拆迁安置房")) {
                blocks.add(refreshRevenueRisk(original));
            } else {
                Block disclosure = risks.update(template.title(), original);
                blocks.add(disclosure != null ? disclosure : block.heading() || !block.missing() && !block.sources().isEmpty()
                    ? block : preserve(original, block));
            }
        }
        if (template.title().startsWith("第五章")) {
            refreshBusinessAnalysis(originals, blocks);
            blocks = projects.apply(template.blocks(), blocks);
        }
        if (template.title().startsWith("第六章")) blocks = audit.apply(template.blocks(), blocks);
        return new Chapter(written.id(), written.title(), blocks, written.reviewed(), written.sourceRevision());
    }

    private Block refreshRevenueRisk(Block original) {
        Amounts total = revenue.get("合计");
        Amounts land = revenue.get("土地开发收入");
        Amounts housing = revenue.get("拆迁安置房销售收入");
        if (total == null || land == null || housing == null
            || total.priorIncome().signum() <= 0 || total.income().signum() <= 0) {
            return new Block(original.id(), original.kind(), "2023年和2024年营业收入及相关业务占比待补充。",
                null, true, "请核对合并财报营业收入、营业成本附注的合计、土地开发及拆迁安置房销售收入。",
                List.of(), original.outlineLevel());
        }
        String text = "2023年和2024年，发行人营业收入分别为" + formatWan(total.priorIncome())
            + "万元和" + formatWan(total.income()) + "万元。土地开发收入占同期营业收入的比重分别为"
            + percentage(land.priorIncome(), total.priorIncome()) + "%和"
            + percentage(land.income(), total.income()) + "%，拆迁安置房销售收入占比分别为"
            + percentage(housing.priorIncome(), total.priorIncome()) + "%和"
            + percentage(housing.income(), total.income()) + "%。";
        int risk = original.text().indexOf("若国家政策、房地产市场行情");
        if (risk >= 0) text += original.text().substring(risk);
        return new Block(original.id(), original.kind(), text, null, false, "",
            List.of(revenueSource.fileName() + " · " + revenueSource.location() + " · 营业收入、营业成本"),
            original.outlineLevel());
    }

    private Block refreshCover(Block original, Block written) {
        String text = original.text();
        if (text.contains("2022年度") && text.contains("债务融资工具")) {
            text = text.replaceFirst("2022年度第[一二三四五六七八九十0-9]+期", "2025年度第〔期次待确认〕期");
        } else if (text.matches("二[〇零]二二年.*")) {
            text = "二〇二五年〔发行月份待确认〕";
        }
        return text.equals(original.text()) ? preserve(original, written) : new Block(original.id(), original.kind(), text, null,
            true, "发行期次或日期待本期发行材料确认。", List.of());
    }

    private Block refreshDefinitions(Block original, Block block) {
        List<List<String>> rows = new ArrayList<>();
        boolean changed = false;
        boolean pending = block.missing();
        for (int r = 0; r < original.rows().size(); r++) {
            List<String> originalRow = original.rows().get(r);
            List<String> row = new ArrayList<>(originalRow);
            if (originalRow.size() >= 3) {
                String label = originalRow.get(0);
                int valueColumn = originalRow.size() - 1;
                String old = originalRow.get(valueColumn);
                if (label.equals("报告期") || label.contains("近两年")) {
                    String value = OLD_YEAR.matcher(old).replaceAll(match -> match.group().equals("2021") ? "2024" : "2023")
                        .replace("2020-2024", "2023-2024").replace("2020—2024", "2023—2024");
                    if (!value.equals(old)) {
                        row.set(valueColumn, value);
                        changed = true;
                    }
                } else if (label.startsWith("本期定向工具") && old.contains("2022年度")) {
                    row.set(valueColumn, "宁海县城投集团有限公司2025年度定向债务融资工具，发行期次和发行金额待确认。");
                    changed = true;
                    pending = true;
                }
            }
            rows.add(row);
        }
        return changed ? new Block(block.id(), block.kind(), "", rows, pending,
            pending ? "本期发行期次和金额以发行文件为准。" : "", List.of()) : preserve(original, block);
    }

    private Block refreshTable(String chapter, Block original, Block block) {
        String header = original.rows().stream().limit(2).map(row -> String.join(" ", row)).reduce("", (a, b) -> a + " " + b);
        if (!header.contains("2020") || !header.contains("2021") || !chapter.startsWith("第五章")) {
            return preserve(original, block);
        }
        List<List<String>> rows = new ArrayList<>();
        for (int r = 0; r < block.rows().size(); r++) {
            List<String> row = new ArrayList<>(block.rows().get(r));
            List<String> old = original.rows().get(r);
            for (int c = 0; c < row.size(); c++) {
                String value = old.get(c);
                if (r < 2) {
                    row.set(c, OLD_YEAR.matcher(value).replaceAll(match -> match.group().equals("2021") ? "2024" : "2023"));
                } else if (c > 0 && NUMERIC_CELL.matcher(value.strip()).matches()) {
                    row.set(c, PENDING);
                }
            }
            rows.add(row);
        }
        if (!refreshRevenue(original.rows(), rows)) return preserve(original, block);
        boolean missing = false;
        boolean latestFirst = header.indexOf("2021") < header.indexOf("2020");
        for (int r = 2; r < rows.size(); r++) {
            for (int c = 1; c < rows.get(r).size(); c++) {
                if (!PENDING.equals(rows.get(r).get(c))) continue;
                String historical = original.rows().get(r).get(c);
                if (!historical.isBlank()) {
                    int year = (c <= 2) == latestFirst ? 2021 : 2020;
                    rows.get(r).set(c, "原" + year + "年：" + historical);
                }
                missing = true;
            }
        }
        List<String> sources = List.of(revenueSource.fileName() + " · " + revenueSource.location() + " · 营业收入、营业成本");
        return new Block(block.id(), block.kind(), "", rows, missing,
            missing ? "标明原年份的数值为模板历史数据，待核实本期对应科目。" : "", sources);
    }

    private Block preserve(Block original, Block candidate) {
        if (!candidate.missing() && !candidate.sources().isEmpty()) return candidate;
        if (!candidate.missing() && candidate.text().equals(original.text())
            && java.util.Objects.equals(candidate.rows(), original.rows())) return original;
        return new Block(original.id(), original.kind(), original.text(), original.rows(), true,
            "未取得足以替换的本期依据，保留原模板内容供核对。", List.of());
    }

    private boolean refreshRevenue(List<List<String>> original, List<List<String>> rows) {
        if (!revenue.containsKey("合计") || rows.size() < 3 || rows.get(2).isEmpty()) return false;
        String type = rows.get(2).get(0);
        boolean cost = type.equals("主营业务成本合计");
        boolean profit = type.equals("主营业务毛利润合计");
        if (!cost && !profit && !type.equals("主营业务收入合计")) return false;
        String firstHeader = original.get(0).stream().filter(cell -> cell.contains("2020") || cell.contains("2021"))
            .findFirst().orElse("");
        boolean latestFirst = firstHeader.contains("2021");
        boolean main = true;
        for (List<String> row : rows.subList(2, rows.size())) {
            if (row.size() != 5) continue;
            String name = row.get(0).strip();
            if (name.startsWith("其他业务")) main = false;
            String key = switch (name) {
                case "主营业务收入合计", "主营业务成本合计", "主营业务毛利润合计" -> "主营业务小计";
                case "其他业务收入合计", "其他业务成本合计", "其他业务毛利润合计" -> "其他业务小计";
                case "综合毛利润", "合计" -> "合计";
                case "房屋拆迁补偿", "房地产拆迁补偿" -> "房屋土地拆迁补偿";
                case "其他" -> "";
                case "租赁" -> main ? "租赁收入" : "";
                default -> revenue.containsKey(name + "收入") ? name + "收入" : name;
            };
            Amounts value = revenue.get(key);
            if (value == null) continue;
            writePeriod(row, value, latestFirst, 1, cost, profit);
            writePeriod(row, value, !latestFirst, 3, cost, profit);
        }
        return true;
    }

    private void refreshBusinessAnalysis(Map<String, Block> originals, List<Block> blocks) {
        Block table = null;
        for (int i = 0; i < blocks.size(); i++) {
            Block paragraph = blocks.get(i);
            if (paragraph.table()) {
                table = paragraph.sources().isEmpty() ? null : paragraph;
                continue;
            }
            String original = originals.get(paragraph.id()).text();
            if (paragraph.heading() || original.startsWith("表5-")) {
                table = null;
                continue;
            }
            if (table == null || table.rows().size() < 3 || table.rows().get(2).isEmpty()) continue;

            String type = table.rows().get(2).get(0).strip();
            if (!List.of("主营业务收入合计", "主营业务成本合计", "主营业务毛利润合计").contains(type)) continue;
            BusinessTable data = new BusinessTable(table.rows());
            String text = businessAnalysis(original, type, data);
            if (text == null || text.isBlank()) continue;
            blocks.set(i, new Block(paragraph.id(), paragraph.kind(), text, null, false, "",
                table.sources(), paragraph.outlineLevel()));
        }
    }

    private String businessAnalysis(String original, String type, BusinessTable data) {
        List<String> activities = List.of("土地开发", "拆迁安置房销售", "水费及污水处理费");
        if (type.equals("主营业务收入合计") && original.matches("(?s)^近两年[，,]\\s*发行人业务收入分别为.*")) {
            return data.describe("合计", "发行人营业收入", null)
                + data.details(List.of("土地开发", "拆迁安置房销售", "水费及污水处理费", "限价房销售"),
                    "收入", "占同期营业收入的比重") + data.change("合计", "营业收入");
        }
        if (type.equals("主营业务成本合计")) {
            if (original.startsWith("近两年，发行人业务成本分别为")) {
                return data.describe("合计", "发行人营业成本", null) + data.change("合计", "营业成本");
            }
            if (original.startsWith("营业成本结构方面")) {
                String details = data.details(activities, "成本", "占同期营业成本的比重");
                return details.isEmpty() ? null : "营业成本结构方面，" + details + data.combinedShare(activities);
            }
        }
        if (type.equals("主营业务毛利润合计")) {
            if (original.startsWith("近两年，发行人毛利润分别为")) {
                String label = data.row("综合毛利润").isEmpty() ? "合计" : "综合毛利润";
                return data.describe(label, "发行人综合毛利润", "综合毛利率")
                    + data.change(label, "综合毛利润")
                    + data.details(activities.subList(0, 2), "毛利润", "毛利率");
            }
            if (original.startsWith("近两年，发行人租赁收入毛利润率")) {
                return data.describe("租赁", "主营业务租赁毛利润", "毛利率");
            }
            if (original.startsWith("近两年，发行人水费及污水处理费毛利率")) {
                return data.describe("水费及污水处理费", "水费及污水处理费毛利润", "毛利率");
            }
        }
        return null;
    }

    private static final class BusinessTable {
        private final List<List<String>> rows;
        private final int prior;
        private final int latest;

        BusinessTable(List<List<String>> rows) {
            this.rows = rows;
            boolean latestFirst = rows.get(0).stream().filter(cell -> cell.contains("2024") || cell.contains("2023"))
                .findFirst().orElse("").contains("2024");
            prior = latestFirst ? 3 : 1;
            latest = latestFirst ? 1 : 3;
        }

        List<String> row(String label) {
            return rows.stream().skip(2).filter(row -> row.size() == 5 && row.get(0).strip().equals(label)
                && NUMBER.matcher(row.get(prior)).matches() && NUMBER.matcher(row.get(latest)).matches())
                .findFirst().orElse(List.of());
        }

        String describe(String label, String subject, String ratio) {
            List<String> row = row(label);
            if (row.isEmpty()) return "";
            String sentence = "2023年和2024年，" + subject + "分别为" + row.get(prior) + "万元和" + row.get(latest) + "万元";
            if (ratio != null && hasRatios(row)) sentence += "，" + ratio + "分别为"
                + row.get(prior + 1) + "%和" + row.get(latest + 1) + "%";
            return sentence + "。";
        }

        String details(List<String> labels, String suffix, String ratio) {
            StringBuilder text = new StringBuilder();
            for (String label : labels) text.append(describe(label, label + suffix, ratio));
            return text.toString();
        }

        String change(String label, String subject) {
            List<String> row = row(label);
            if (row.isEmpty()) return "";
            BigDecimal before = decimal(row.get(prior));
            BigDecimal change = decimal(row.get(latest)).subtract(before);
            String prefix = "2024年" + subject + "较2023年";
            if (change.signum() == 0) return prefix + "持平。";
            String amount = prefix + (change.signum() > 0 ? "增加" : "减少") + change.abs().toPlainString() + "万元";
            return amount + (before.signum() > 0 ? (change.signum() > 0 ? "，增幅为" : "，降幅为")
                + change.abs().movePointRight(2).divide(before, 2, RoundingMode.HALF_UP).toPlainString() + "%" : "") + "。";
        }

        String combinedShare(List<String> labels) {
            List<List<String>> components = labels.stream().map(this::row).toList();
            if (components.stream().anyMatch(row -> row.isEmpty() || !hasRatios(row))) return "";
            BigDecimal before = BigDecimal.ZERO;
            BigDecimal after = BigDecimal.ZERO;
            for (List<String> row : components) {
                before = before.add(decimal(row.get(prior + 1)));
                after = after.add(decimal(row.get(latest + 1)));
            }
            return "上述三项成本合计占同期营业成本的比重分别为" + before.toPlainString() + "%和" + after.toPlainString() + "%。";
        }

        private boolean hasRatios(List<String> row) {
            return NUMBER.matcher(row.get(prior + 1)).matches() && NUMBER.matcher(row.get(latest + 1)).matches();
        }

        private BigDecimal decimal(String value) {
            return new BigDecimal(value.replace(",", ""));
        }
    }

    private void writePeriod(List<String> row, Amounts value, boolean latest, int column, boolean cost, boolean profit) {
        BigDecimal income = value.income(latest);
        BigDecimal expense = value.cost(latest);
        Amounts total = revenue.get("合计");
        BigDecimal amount = profit ? income.subtract(expense) : cost ? expense : income;
        BigDecimal denominator = profit ? income : cost ? total.cost(latest) : total.income(latest);
        row.set(column, formatWan(amount));
        row.set(column + 1, denominator.signum() == 0 ? "不适用" : percentage(amount, denominator));
    }

    private static String formatWan(BigDecimal amount) {
        DecimalFormat format = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.ROOT));
        format.setRoundingMode(RoundingMode.HALF_UP);
        return format.format(amount.movePointLeft(4));
    }

    private static String percentage(BigDecimal amount, BigDecimal total) {
        return amount.movePointRight(2).divide(total, 2, RoundingMode.HALF_UP).toPlainString();
    }

    private static Map<String, Amounts> revenueRows(String page) {
        Map<String, Amounts> result = new HashMap<>();
        boolean inSection = false;
        for (String line : page.split("\\R")) {
            if (line.contains("营业收入、营业成本")) inSection = true;
            if (!inSection) continue;
            if (line.contains("税金及附加")) break;
            var matcher = NUMBER.matcher(line);
            String label = null;
            List<BigDecimal> values = new ArrayList<>();
            while (matcher.find()) {
                if (label == null) label = line.substring(0, matcher.start()).replaceAll("\\s+", "")
                    .replaceFirst("^[一二]、", "");
                values.add(new BigDecimal(matcher.group().replace(",", "")));
            }
            if (values.size() == 4 && !"其他".equals(label)) {
                result.put(label, new Amounts(values.get(0), values.get(1), values.get(2), values.get(3)));
            }
        }
        return Map.copyOf(result);
    }
}
