package org.ruoyi.service.prospectus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import static org.ruoyi.service.prospectus.ProspectusContent.*;

/** Conservative backfill from the rows of the uploaded signed financial statements. */
final class ProspectusMainStatements {
    private static final Pattern PAGE = Pattern.compile("^第\\s*(\\d+)\\s*页");
    private static final Pattern VALUE = Pattern.compile("[-−－]?(?:[1-9]\\d{0,2}(?:[,，. ]+\\d{3})+|0|[1-9]\\d*)[.。．,，] ?\\d{2}");
    private static final Pattern INTEGER_AMOUNT = Pattern.compile("[-−－]?(?:[1-9]\\d{0,2}(?:[,，]\\d{3})+|0|[1-9]\\d*)");
    private static final Pattern UNIT = Pattern.compile("(?:单位[：:，,]?(?:人民币)?|人民币)(亿元|万元|千元|元)");
    private static final Pattern ROW = Pattern.compile("^(.*?[\\p{IsHan}][）):：、。]?)[\\t ]{2,}(.*)$");
    private static final Pattern ANNUAL_TABLE = Pattern.compile("^(?:[1-8][、.．])?(合并|母公司)(资产负债表|利润表|现金流量表|所有者权益变动表)$");
    private static final Pattern NOTE_START = Pattern.compile("^[一二三四五六七八九十]+[、.．]合并财务报表(?:重要|主要)项目(?:注释|附注)$");
    private static final Pattern NOTE_END = Pattern.compile(
        "^[一二三四五六七八九十]+[、.．](?:母公司.*|关联方.*|关联交易.*|承诺.*|或有事项.*|资产负债表日后.*|其他重要事项.*|金融工具.*|在其他主体中的权益.*)");
    private static final Pattern NOTE_ITEM = Pattern.compile("^[（(][一二三四五六七八九十]+[）)](.+)$");
    private static final Pattern NOTE_UNIT = Pattern.compile("本附注金额单位均为人民币(亿元|万元|千元|元)");
    private static final Pattern NOTE_TOTAL = Pattern.compile("^合\\s*计[\\t ]{2,}(.*)$");
    private static final Set<String> NET_VALUE_NOTES = Set.of("在建工程", "存货", "合同资产");
    private static final Set<String> BALANCE_NOTES = Set.of("货币资金", "其他应收款", "应付债券", "其他流动资产",
        "长期股权投资", "短期借款", "应付账款", "合同负债", "应交税费", "其他应付款", "长期借款");
    private static final Set<String> INCOME_NOTES = Set.of("营业收入、营业成本", "税金及附加", "财务费用", "其他收益",
        "投资收益", "公允价值变动收益", "信用减值损失", "资产减值损失", "营业外收入", "营业外支出", "所得税费用");
    private static final String OPERATING_CASH_NET = "经营活动产生的现金流量净额";
    private static final Set<String> CASH_ITEMS = Set.of("库存现金", "银行存款", "其他货币资金");
    private static final Set<String> SHORT_LOAN_ITEMS = Set.of("信用借款", "保证借款", "抵押借款", "质押借款",
        "保证抵押借款", "保证质押借款", "短期借款利息");
    static final List<String> CURRENT_MATURITY_ITEMS = List.of("一年内到期的长期借款", "一年内到期的应付债券",
        "一年内到期的长期应付款", "一年内到期的长期借款利息", "一年内到期的应付债券利息",
        "一年内到期的长期应付款利息", "合计");
    private final Map<Key, List<Candidate>> data = new HashMap<>();

    private record Key(int table, int year, boolean interim, String label) { }
    record Evidence(String reference, String file, String location, String raw, String unit, BigDecimal yuan, boolean comparative) { }
    record Fact(int table, int year, boolean interim, String item, String status, BigDecimal filledWan,
                List<String> selectedSources, List<Evidence> evidence) { }
    private record Candidate(BigDecimal yuan, Source source, boolean comparative, String raw, String unit) {
        BigDecimal wan() {
            return yuan.movePointLeft(4).setScale(2, RoundingMode.HALF_UP);
        }
    }
    private record Resolution(Candidate value, List<Candidate> used, boolean conflict, boolean review, String status) { }

    List<Fact> facts() {
        return data.entrySet().stream()
            .sorted(Map.Entry.comparingByKey(java.util.Comparator.comparingInt(Key::table)
                .thenComparing(Key::year).thenComparing(Key::interim).thenComparing(Key::label)))
            .map(entry -> {
                Key key = entry.getKey();
                var values = entry.getValue();
                var resolved = resolveStatement(key.table(), key.label(), values);
                var refs = new LinkedHashSet<String>();
                collectReferences(resolved, refs);
                return new Fact(key.table(), key.year(), key.interim(), key.label(), resolved.status(),
                    resolved.value() == null ? null : resolved.value().wan(), List.copyOf(refs), values.stream()
                    .map(v -> new Evidence(v.source().reference(), v.source().fileName(), v.source().location(),
                        v.raw(), v.unit(), v.yuan(), v.comparative())).toList());
            }).toList();
    }

    ProspectusMainStatements(List<Source> sources, List<Integer> audited, YearMonth interim) {
        Map<String, TreeMap<Integer, Source>> reports = new HashMap<>();
        for (Source source : sources) {
            var page = PAGE.matcher(source.location());
            if (!page.find() || !source.fileName().matches(".*(?:财务报告|财务报表|审计报告|年报|年度报告).*")) continue;
            String id = source.reference().replaceFirst("-[^-]+$", "");
            reports.computeIfAbsent(id, ignored -> new TreeMap<>()).put(Integer.parseInt(page.group(1)), source);
        }
        for (var pages : reports.values()) {
            String name = pages.firstEntry().getValue().fileName();
            if (interim != null && name.matches(".*" + interim.getYear() + "年.*(?:半年|季度|[369]月).*")) {
                readReport(pages, interim.getYear(), interim.getMonthValue());
            } else if (name.contains("年度报告")) {
                audited.stream().filter(year -> name.matches(".*" + year + "年?年度报告.*")).findFirst()
                    .ifPresent(year -> readAnnualStatements(pages, year));
            } else if (name.contains("审计") || name.contains("年报")) {
                audited.stream().filter(year -> name.contains(year + "年度") || name.contains(year + "年年度")).findFirst()
                    .ifPresent(year -> readReport(pages, year, 12));
            }
            int reportYear = ProspectusChapterSix.reportYear(name);
            if (audited.contains(reportYear)) readConsolidatedNotes(pages, reportYear);
        }
    }

    private void readConsolidatedNotes(TreeMap<Integer, Source> pages, int year) {
        String unit = "";
        boolean consolidated = false;
        String item = "";
        boolean heading = false;
        boolean netValueHeading = false;
        boolean deductionSeen = false;
        for (Source source : pages.values()) {
            if (source.location().contains("OCR")) {
                consolidated = false;
                continue;
            }
            for (String line : source.text().lines().toList()) {
                String clean = compact(line);
                var units = NOTE_UNIT.matcher(clean);
                if (units.find()) unit = units.group(1);
                var topic = NOTE_ITEM.matcher(clean);
                if (NOTE_START.matcher(clean).matches() || NOTE_END.matcher(clean).matches()) {
                    consolidated = NOTE_START.matcher(clean).matches();
                    item = "";
                } else if (topic.matches()) {
                    item = topic.group(1);
                    heading = false;
                    netValueHeading = false;
                    deductionSeen = false;
                } else if (consolidated && !unit.isEmpty()) {
                    if ((clean.contains("金额单位") || clean.matches(".*单位[：:].*")) && !clean.contains("人民币" + unit)) {
                        item = "";
                        continue;
                    }
                    boolean intangible = item.equals("无形资产");
                    boolean deferredExpense = item.equals("长期待摊费用");
                    boolean netValue = NET_VALUE_NOTES.contains(item);
                    boolean income = INCOME_NOTES.contains(item);
                    boolean cashSupplement = item.equals("合并现金流量表");
                    boolean currentMaturity = item.equals("一年内到期的非流动负债");
                    boolean acceptableTopic = intangible || deferredExpense || netValue || cashSupplement
                        || currentMaturity || BALANCE_NOTES.contains(item) || income;
                    if (!acceptableTopic) continue;
                    String columnOrder = intangible ? "期初余额本期增加额本期减少额期末余额"
                        : deferredExpense ? "期初余额本期增加额本期摊销额其他减少额期末余额"
                        : income || cashSupplement ? "本期发生额上期发生额" : "期末余额期初余额";
                    if (clean.contains(columnOrder) || !intangible && !deferredExpense && !income && clean.contains("期末数期初数")) {
                        heading = true;
                    }
                    if (netValue && clean.matches(".*账面余额.{0,12}账面价值.*账面余额.{0,12}账面价值.*")) netValueHeading = true;
                    if (item.equals("营业收入、营业成本") && clean.matches("(?:项目)?收入成本收入成本")) netValueHeading = true;
                    if (item.equals("长期借款") && clean.matches("减[：:]?一年内到期部分.*")
                        || item.equals("长期股权投资") && clean.matches("减[：:]?长期股权投资减值准备.*")) deductionSeen = true;
                    if (item.equals("货币资金") && clean.startsWith("受限制的货币资金")) item = "";
                    if (!heading || item.isEmpty() || netValue && !netValueHeading
                        || (item.equals("长期借款") || item.equals("长期股权投资")) && !deductionSeen) continue;
                    if (cashSupplement) {
                        var detail = ROW.matcher(line.strip());
                        if (!detail.matches()) continue;
                        String label = ProspectusStatements.label(detail.group(1));
                        var values = amountTokens(detail.group(2), true);
                        if (values.size() == 2 && (label.equals("净利润") || label.equals(OPERATING_CASH_NET))) {
                            addNotePair(label.equals("净利润") ? 5 : 6, year, label, values, unit, source, item);
                        }
                        continue;
                    }
                    if (item.equals("货币资金") || item.equals("财务费用") || item.equals("短期借款") || currentMaturity) {
                        var detail = ROW.matcher(line.strip());
                        if (detail.matches()) {
                            String label = ProspectusStatements.label(detail.group(1));
                            var values = amountTokens(detail.group(2), true);
                            if (values.size() == 2 && item.equals("货币资金") && CASH_ITEMS.contains(label)) {
                                addNotePair(13, year, label, values, unit, source, item);
                            } else if (values.size() == 2 && item.equals("财务费用")
                                && (label.equals("利息费用") || label.equals("利息收入"))) {
                                addNotePair(5, year, label, values, unit, source, item);
                            } else if (values.size() == 2 && item.equals("短期借款") && SHORT_LOAN_ITEMS.contains(label)) {
                                addNotePair(32, year, label, values, unit, source, item);
                            } else if (values.size() == 2 && currentMaturity && CURRENT_MATURITY_ITEMS.contains(label)
                                && !label.equals("合计")) {
                                addNotePair(37, year, label, values, unit, source, item);
                            }
                        }
                    }
                    var row = (intangible ? ROW : NOTE_TOTAL).matcher(line.strip());
                    if (!row.matches()) continue;
                    if (intangible && !ProspectusStatements.label(row.group(1)).equals("无形资产账面价值合计")) continue;
                    String cellsText = row.group(intangible ? 2 : 1);
                    List<String> amounts = amountTokens(cellsText, true);
                    if (intangible) {
                        String[] cells = cellsText.strip().split("[\\t ]{2,}");
                        if (cells.length != 4 || !amountTokens(cells[0], true).equals(List.of(cells[0]))
                            || !amountTokens(cells[3], true).equals(List.of(cells[3]))) continue;
                        amounts = List.of(cells[3], cells[0]);
                    } else if (deferredExpense) amounts = deferredBalances(amounts);
                    else if (netValue) amounts = netBalances(amounts);
                    if (item.equals("营业收入、营业成本")) {
                        if (!netValueHeading || amounts.size() != 4) continue;
                        addNotePair(5, year, "营业收入", List.of(amounts.get(0), amounts.get(2)), unit, source, item);
                        addNotePair(5, year, "营业成本", List.of(amounts.get(1), amounts.get(3)), unit, source, item);
                        item = "";
                        continue;
                    }
                    if (amounts.size() != 2) continue;
                    addNotePair(income ? 5 : 4, year, item, amounts, unit, source, item);
                    if (item.equals("货币资金")) addNotePair(13, year, "合计", amounts, unit, source, item);
                    if (item.equals("短期借款")) addNotePair(32, year, "合计", amounts, unit, source, item);
                    if (currentMaturity) addNotePair(37, year, "合计", amounts, unit, source, item);
                    item = "";
                }
            }
        }
    }

    private void addNotePair(int table, int year, String label, List<String> amounts, String unit, Source source, String topic) {
        Source reference = new Source(source.reference(), source.fileName(),
            source.location() + " · 合并附注 " + topic, source.text());
        add(new Key(table, year, false, label), number(amounts.get(0)).multiply(factor(unit)),
            reference, false, amounts.get(0), unit);
        add(new Key(table, year - 1, false, label), number(amounts.get(1)).multiply(factor(unit)),
            reference, true, amounts.get(1), unit);
    }

    private static List<String> netBalances(List<String> amounts) {
        if (amounts.size() != 4 && amounts.size() != 6) return List.of();
        int width = amounts.size() / 2;
        for (int start : List.of(0, width)) {
            BigDecimal carryingValue = number(amounts.get(start));
            if (width == 3) carryingValue = carryingValue.subtract(number(amounts.get(start + 1)));
            if (carryingValue.compareTo(number(amounts.get(start + width - 1))) != 0) return List.of();
        }
        return List.of(amounts.get(width - 1), amounts.get(amounts.size() - 1));
    }

    private static List<String> deferredBalances(List<String> amounts) {
        if (amounts.size() != 4 && amounts.size() != 5) return List.of();
        int end = amounts.size() - 1;
        BigDecimal closing = number(amounts.get(0)).add(number(amounts.get(1))).subtract(number(amounts.get(2)));
        if (end == 4) closing = closing.subtract(number(amounts.get(3)));
        return closing.compareTo(number(amounts.get(end))) == 0 ? List.of(amounts.get(end), amounts.get(0)) : List.of();
    }

    private void readAnnualStatements(TreeMap<Integer, Source> pages, int year) {
        int section = 0;
        int first = 0;
        BigDecimal factor = null;
        for (var entry : pages.entrySet()) {
            Source page = entry.getValue();
            if (page.location().contains("OCR")) {
                section = 0;
                continue;
            }
            List<String> lines = page.text().lines().toList();
            int from = 0;
            while (from < lines.size()) {
                var title = ANNUAL_TABLE.matcher(compact(lines.get(from)));
                if (title.matches()) {
                    int next = from + 1;
                    while (next < lines.size() && !ANNUAL_TABLE.matcher(compact(lines.get(next))).matches()) next++;
                    String details = String.join("\n", lines.subList(from, next));
                    String heading = compact(String.join("", lines.subList(from, Math.min(next, from + 16))));
                    int kind = switch (title.group(2)) {
                        case "资产负债表" -> 0;
                        case "利润表" -> 1;
                        case "现金流量表" -> 2;
                        default -> -1;
                    };
                    if (first > 0 && kind < 0) return;
                    section = 0;
                    if (kind >= 0 && heading.contains(year + (kind == 0 ? "年12月" : "年度"))) {
                        if (first == 0 && kind == 0 && title.group(1).equals("合并")
                            && heading.contains("期末余额")) first = entry.getKey();
                        if (first > 0) {
                            Source slice = new Source(page.reference(), page.fileName(), page.location(), details);
                            factor = unit(slice, factor);
                            if (factor != null) {
                                section = (title.group(1).equals("合并") ? 4 : 7) + kind;
                                readPage(slice, section, year, 12, factor, true);
                            }
                        }
                    }
                    from = next;
                } else {
                    int next = from + 1;
                    while (next < lines.size() && !ANNUAL_TABLE.matcher(compact(lines.get(next))).matches()) next++;
                    if (section != 0) {
                        Source slice = new Source(page.reference(), page.fileName(), page.location(),
                            String.join("\n", lines.subList(from, next)));
                        readPage(slice, section, year, 12, factor, true);
                    }
                    from = next;
                }
            }
            if (first > 0 && entry.getKey() - first >= 18) break;
        }
    }

    private void readReport(TreeMap<Integer, Source> pages, int year, int month) {
        for (int balanceTable : List.of(4, 7)) {
            String scope = balanceTable == 4 ? "合并" : "母公司";
            String other = balanceTable == 4 ? "母公司" : "合并";
            int first = pages.entrySet().stream().filter(e -> e.getKey() <= 18)
                .filter(e -> head(e.getValue()).contains(scope + "资产负债"))
                .filter(e -> !head(e.getValue()).contains("续"))
                .filter(e -> head(e.getValue()).contains("期末") || compact(e.getValue().text()).contains("货币资金"))
                .mapToInt(Map.Entry::getKey).findFirst().orElse(0);
            if (first == 0) continue;
            String date = year + "年" + month + "月";
            if (!head(pages.get(first)).contains(date) && !head(pages.get(first + 1)).contains(date)) continue;
            BigDecimal factor = unit(pages.get(first), unit(pages.get(first + 1), null));
            if (factor == null) continue;
            readPage(pages.get(first), balanceTable, year, month, factor);
            for (var entry : pages.subMap(first + 1, first + 6).entrySet()) {
                Source page = entry.getValue();
                String h = head(page);
                String body = compact(page.text());
                if (h.contains(other + "资产负债") || h.contains("所有者权益变动表")) break;
                int offset = entry.getKey() - first;
                if (offset == 1 && (h.contains("资产负债") || body.contains("负债合计") && body.contains("流动负债"))) {
                    readPage(page, balanceTable, year, month, factor);
                } else if (offset >= 2 && (h.contains("利润表") || body.contains("营业利润") && body.contains("净利润"))
                    && !h.contains(other + "利润表") && periodHeading(h, year, month)) {
                    readPage(page, balanceTable + 1, year, month, factor);
                } else if (offset >= 2 && (h.contains("现金流量表") || body.contains("经营活动") && body.contains("筹资活动"))
                    && !h.contains(other + "现金流量表") && periodHeading(h, year, month)) {
                    readPage(page, balanceTable + 2, year, month, factor);
                }
            }
        }
    }

    private boolean periodHeading(String heading, int year, int month) {
        return month == 12 ? heading.contains(year + "年度")
            : Pattern.compile(year + "年1[-—–~至]" + month + "月").matcher(heading).find();
    }

    private BigDecimal unit(Source source, BigDecimal fallback) {
        var match = UNIT.matcher(head(source));
        if (!match.find()) return fallback;
        return factor(match.group(1));
    }

    private static BigDecimal factor(String unit) {
        return switch (unit) {
            case "亿元" -> BigDecimal.ONE.movePointRight(8);
            case "万元" -> BigDecimal.ONE.movePointRight(4);
            case "千元" -> BigDecimal.ONE.movePointRight(3);
            default -> BigDecimal.ONE;
        };
    }

    private void readPage(Source source, int table, int year, int month, BigDecimal inheritedUnit) {
        readPage(source, table, year, month, inheritedUnit, false);
    }

    private void readPage(Source source, int table, int year, int month, BigDecimal inheritedUnit, boolean integers) {
        BigDecimal factor = unit(source, inheritedUnit);
        for (String line : source.text().lines().toList()) {
            var row = ROW.matcher(line.strip());
            if (!row.matches()) continue;
            String label = ProspectusStatements.label(row.group(1));
            if ((table == 4 || table == 7) && source.location().contains("OCR") && label.equals("长期待排费用")) {
                label = "长期待摊费用";
            }
            if (label.isBlank()) continue;
            // A single OCR amount cannot be attributed to the current or comparison column.
            List<String> originalAmounts = amountTokens(row.group(2), integers);
            String unit = factor.compareTo(BigDecimal.ONE) == 0 ? "元" : factor.compareTo(BigDecimal.valueOf(1000)) == 0 ? "千元"
                : factor.compareTo(BigDecimal.valueOf(10000)) == 0 ? "万元" : "亿元";
            if (originalAmounts.size() != 2) {
                if (table == 6 && month == 12 && label.equals(OPERATING_CASH_NET) && source.location().contains("OCR")) {
                    var columns = numericColumns(row.group(2)).filter(token -> VALUE.matcher(token).matches()).toList();
                    if (columns.size() == 2 && !validDecimal(columns.get(0)) && validDecimal(columns.get(1))) {
                        String comparison = columns.get(1);
                        var anchored = new Source(source.reference(), source.fileName(), source.location() + " · 残损列后比较值", source.text());
                        add(new Key(table, year - 1, false, label), number(comparison).multiply(factor), anchored, true, comparison, unit);
                    }
                }
                continue;
            }
            add(new Key(table, year, month < 12, label), number(originalAmounts.get(0)).multiply(factor),
                source, false, originalAmounts.get(0), unit);
            if (month == 12 || table == 4 || table == 7) {
                add(new Key(table, year - 1, false, label), number(originalAmounts.get(1)).multiply(factor),
                    source, true, originalAmounts.get(1), unit);
            }
        }
    }

    private static List<String> amountTokens(String row, boolean integers) {
        return numericColumns(row)
            .filter(token -> validDecimal(token) || integers && INTEGER_AMOUNT.matcher(token).matches())
            .toList();
    }

    private static java.util.stream.Stream<String> numericColumns(String row) {
        return java.util.Arrays.stream(row.split("[\\t ]{2,}|[|]"))
            .map(part -> part.strip().replaceAll("^[\\[({]+|[\\])}]+$", "").strip());
    }

    private static boolean validDecimal(String token) {
        if (!VALUE.matcher(token).matches()) return false;
        String compact = compact(token);
        int separator = compact.length() - 3;
        // An isolated comma can be a truncated thousands group in scans, for example "1,83".
        return !",，".contains(String.valueOf(compact.charAt(separator)))
            || compact.substring(0, separator).matches(".*[,，.]\\d{3}$");
    }

    private static BigDecimal number(String raw) {
        boolean decimal = VALUE.matcher(raw).matches();
        String token = compact(raw);
        int end = decimal ? token.length() - 3 : token.length();
        String integral = token.substring(0, end).replaceAll("[.,，]", "").replace('−', '-').replace('－', '-');
        return new BigDecimal(decimal ? integral + "." + token.substring(end + 1) : integral);
    }

    private void add(Key key, BigDecimal amount, Source source, boolean comparative, String raw, String unit) {
        data.computeIfAbsent(key, ignored -> new ArrayList<>()).add(new Candidate(amount, source, comparative, raw, unit));
    }

    private List<Candidate> candidates(int table, int year, String label) {
        return data.getOrDefault(new Key(table, year, false, label), List.of());
    }

    Block composition(Block table, int number, List<Integer> years) {
        List<List<String>> original = table.rows();
        if (years.size() != 2 || original.size() < 3 || original.get(0).size() != 3
            || original.subList(1, original.size()).stream().anyMatch(row -> row.size() != 5)
            || !original.get(1).get(1).equals("金额") || !original.get(1).get(3).equals("金额")) return table;
        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of(original.get(0).get(0), years.get(0) + "年12月31日", years.get(1) + "年12月31日"));
        rows.add(original.get(1));
        var refs = new LinkedHashSet<String>();
        int filled = 0;
        int pending = 0;
        for (List<String> originalRow : original.subList(2, original.size())) {
            String label = ProspectusStatements.label(originalRow.get(0));
            if (number == 11 && (label.equals("流动资产") || label.equals("非流动资产"))) label += "合计";
            if (number == 31 && (label.equals("流动负债") || label.equals("非流动负债"))) label += "合计";
            String total = switch (number) {
                case 12 -> "流动资产合计";
                case 21 -> "非流动资产合计";
                case 30, 31 -> "负债合计";
                case 38 -> "非流动负债合计";
                case 42 -> "所有者权益合计";
                default -> "资产总计";
            };
            List<String> row = new ArrayList<>();
            row.add(originalRow.get(0));
            for (int year : years) {
                Resolution amount = resolve(candidates(4, year, label));
                Resolution base = resolve(candidates(4, year, total));
                BigDecimal value = amount.value() == null ? null : amount.value().yuan();
                row.add(value == null ? "待补充" : String.format(Locale.ROOT, "%,.2f", value.movePointLeft(4)));
                if (value != null) collectReferences(amount, refs);
                if (value == null || amount.review() || base.value() == null || base.review() || base.value().yuan().signum() <= 0) {
                    row.add("待补充");
                    pending += value == null ? 2 : 1;
                    filled += value == null ? 0 : 1;
                } else {
                    collectReferences(base, refs);
                    row.add(value.movePointRight(2).divide(base.value().yuan(), 2, RoundingMode.HALF_UP).toPlainString());
                    filled += 2;
                }
            }
            rows.add(List.copyOf(row));
        }
        return new Block(table.id(), table.kind(), "", rows, pending > 0,
            "财务分析按主表：已取数或计算 " + filled + " 项，待核 " + pending
                + " 项。单来源扫描值可作为待核金额，比例使用已核实的同年、同口径原值。",
            List.copyOf(refs), table.outlineLevel());
    }

    private static Resolution resolve(List<Candidate> candidates) {
        if (candidates.isEmpty()) return new Resolution(null, List.of(), false, false, "未定位");
        var nativeText = candidates.stream().filter(c -> !c.source().location().contains("OCR")).toList();
        var considered = nativeText.isEmpty() ? candidates : nativeText;
        Candidate preferred = considered.stream().filter(c -> !c.comparative()).findFirst().orElse(considered.get(0));
        if (considered.stream().anyMatch(c -> c.wan().compareTo(preferred.wan()) != 0)) {
            return new Resolution(null, List.of(), true, false, "来源冲突");
        }
        boolean exactDiff = considered.stream().anyMatch(c -> c.yuan().compareTo(preferred.yuan()) != 0);
        boolean review = exactDiff || nativeText.isEmpty()
            && considered.stream().map(c -> c.source().fileName()).distinct().count() < 2;
        boolean usesTextOverScan = !nativeText.isEmpty()
            && candidates.stream().anyMatch(c -> c.wan().compareTo(preferred.wan()) != 0);
        return new Resolution(preferred, considered, false, review,
            exactDiff ? "展示金额一致，原值待核" : review ? "识别待核" : usesTextOverScan ? "按正式文本取数" : "已取数");
    }

    private static Resolution resolveStatement(int table, String label, List<Candidate> candidates) {
        if (table == 6 && label.equals(OPERATING_CASH_NET)) {
            var note = candidates.stream().filter(c -> c.source().location().contains("合并附注 合并现金流量表")).toList();
            if (note.isEmpty()) {
                return resolve(candidates.stream().filter(c -> !c.source().location().contains("残损列后比较值")).toList());
            }
            var report = candidates.stream().filter(c -> !note.contains(c)).toList();
            if (report.isEmpty()) return new Resolution(null, List.of(), false, false, "补充资料已定位，待与主表核对");
            if (report.stream().anyMatch(c -> note.stream().anyMatch(n -> c.wan().compareTo(n.wan()) != 0))) {
                return new Resolution(null, List.of(), true, false, "主表与附注金额不一致");
            }
        }
        return resolve(candidates);
    }

    private static void collectReferences(Resolution resolution, LinkedHashSet<String> refs) {
        for (Candidate candidate : resolution.used()) {
            Source from = candidate.source();
            refs.add(from.fileName() + " · " + from.location() + (candidate.comparative() ? " · 比较列" : ""));
        }
    }

    Block fill(Block block, int table, List<Integer> years, YearMonth interim) {
        List<List<String>> rows = new ArrayList<>();
        rows.add(block.rows().get(0));
        var sources = new LinkedHashSet<String>();
        int filled = 0;
        int unconfirmed = 0;
        int pending = 0;
        int conflicts = 0;
        for (var original : block.rows().subList(1, block.rows().size())) {
            List<String> row = new ArrayList<>(original);
            String label = ProspectusStatements.label(row.get(0));
            if (table == 13 && label.equals("现金")) label = "库存现金";
            for (int c = 1; c < row.size(); c++) {
                if (!row.get(c).isBlank() && !"待补充".equals(row.get(c))) continue;
                boolean expected = "待补充".equals(row.get(c));
                boolean partial = interim != null && c == 1;
                int yearIndex = c - (interim == null ? 1 : 2);
                if (!partial && yearIndex >= years.size()) {
                    if (expected) pending++;
                    continue;
                }
                int year = partial ? interim.getYear() : years.get(yearIndex);
                int statement = table == 46 ? 6 : table == 47 ? 5 : table;
                List<Candidate> candidates = data.getOrDefault(new Key(statement, year, partial, label), List.of());
                if (table == 47 && label.equals("毛利率")) {
                    Resolution income = resolve(candidates(5, year, "营业收入"));
                    Resolution cost = resolve(candidates(5, year, "营业成本"));
                    if (income.value() == null || income.review() || cost.value() == null || cost.review()
                        || income.value().yuan().signum() <= 0) {
                        pending++;
                        continue;
                    }
                    BigDecimal margin = income.value().yuan().subtract(cost.value().yuan()).movePointRight(2)
                        .divide(income.value().yuan(), 2, RoundingMode.HALF_UP);
                    row.set(c, margin.toPlainString());
                    collectReferences(income, sources);
                    collectReferences(cost, sources);
                    filled++;
                    continue;
                }
                Resolution resolved = resolveStatement(statement, label, candidates);
                if (resolved.value() == null || (table == 46 || table == 47) && resolved.review()) {
                    if (expected || resolved.conflict()) pending++;
                    if (resolved.conflict()) conflicts++;
                    continue;
                }
                if (resolved.review()) unconfirmed++;
                row.set(c, String.format(Locale.ROOT, "%,.2f", resolved.value().wan()));
                filled++;
                collectReferences(resolved, sources);
            }
            rows.add(List.copyOf(row));
        }
        String rule = switch (table) {
            case 13 -> "主表按报表附注取货币资金构成";
            case 32 -> "主表按报表附注取短期借款分类";
            case 37 -> "主表按报表附注取一年内到期的非流动负债明细";
            case 46 -> "主表按报表取合并现金流量表";
            case 47 -> "主表按报表取合并利润表，毛利率用原值计算";
            default -> "主表按报表、科目、期间及原单位换算为万元";
        };
        String note = rule + "：已回填 " + filled + " 项，待确认 " + pending
            + " 项（其中来源冲突 " + conflicts + " 项），已回填金额的原值有 " + unconfirmed + " 项需对照原页复核。"
            + " 未定位、列位不明或冲突的数据保留待补充。";
        return new Block(block.id(), block.kind(), "", rows, pending > 0 || unconfirmed > 0, note, List.copyOf(sources),
            block.outlineLevel());
    }

    private static String head(Source source) {
        return source == null ? "" : compact(source.text().lines().limit(9).reduce("", String::concat));
    }

    private static String compact(String value) {
        return value.replaceAll("\\s+", "");
    }
}
