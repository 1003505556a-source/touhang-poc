package org.ruoyi.service.prospectus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import static org.ruoyi.service.prospectus.ProspectusContent.*;

final class ProspectusRiskDisclosures {
    private static final Pattern REPORT = Pattern.compile("(20\\d{2})年(度经审计|半年度)");
    private static final Pattern AMOUNT = Pattern.compile("-?(?:\\d{1,3}(?:,\\d{3})+|\\d+)\\.\\d{2}");
    private static final Pattern PAGE = Pattern.compile("^第\\s*(\\d+)\\s*页");
    private static final Pattern OUTSIDE = Pattern.compile("(?m)^\\d+\\s*\\|\\s*\\|\\s*小计\\s*\\|\\s*\\|\\s*([\\d,]+\\.\\d{2})\\s*\\|");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu年M月d日");
    private final LocalDate latest;
    private final List<Debt> borrowings;
    private final BigDecimal guarantee;
    private final List<String> guaranteeRefs;
    private final String guaranteeShare;
    private final List<Source> subsidiaries;
    private final int subsidiaryCount;

    private record Debt(String name, BigDecimal current, BigDecimal prior, String reference) { }

    ProspectusRiskDisclosures(List<Source> evidence, ProspectusAudit audit) {
        latest = evidence.stream().map(source -> reportDate(source.fileName())).filter(java.util.Objects::nonNull)
            .max(LocalDate::compareTo).orElse(null);
        int year = latest == null ? 0 : latest.getYear();
        boolean annual = latest != null && latest.getMonthValue() == 12;
        List<Source> report = annual ? evidence.stream()
            .filter(source -> latest.equals(reportDate(source.fileName())))
            .sorted(Comparator.comparingInt(source -> pageNumber(source.location()))).toList() : List.of();
        borrowings = new ArrayList<>();
        addDebt(report, "短期借款分类", "短期借款");
        addDebt(report, "(二十九)长期借款", "长期借款（扣除一年内到期部分）");
        addDebt(report, "应付债券情况", "应付债券");

        var guaranteeSources = new ArrayList<String>();
        guarantee = annual ? outsideGuarantee(evidence, report, year, guaranteeSources) : null;
        var equity = guarantee == null ? null : audit.equity(year);
        guaranteeShare = equity == null || equity.yuan().signum() <= 0 ? ""
            : guarantee.movePointRight(6).divide(equity.yuan(), 2, RoundingMode.HALF_UP).toPlainString() + "%";
        if (!guaranteeShare.isEmpty()) guaranteeSources.add(equity.reference());
        guaranteeRefs = List.copyOf(guaranteeSources);

        subsidiaries = annual ? audit.subsidiarySources(year) : List.of();
        subsidiaryCount = audit.subsidiaryRows(subsidiaries).size() - 1;
    }

    Block update(String chapter, Block original) {
        boolean notice = chapter.equals("重要提示");
        if (original.heading() || !(notice || chapter.startsWith("第二章"))) return null;
        String text = original.text();
        String flat = compact(text);
        String when = latest == null ? "最新一期" : latest.format(DATE);
        if (flat.startsWith("发行人有息负债主要包括") && flat.contains("有息负债规模分别为")) {
            if (borrowings.isEmpty()) {
                return paragraph(original, "截至" + when + "，发行人合并口径有息负债余额和可比变动待补充。", List.of(), true);
            }
            var details = borrowings.stream().map(debt -> debt.name() + "账面余额分别为" + wan(debt.prior())
                + "万元和" + wan(debt.current()) + "万元").toList();
            return paragraph(original, (latest.getYear() - 1) + "年末和" + latest.getYear() + "年末，"
                + String.join("，", details) + "。有息负债合计及同比待补充，需核对一年内到期部分、长期应付款和其他应付款中的有息部分。"
                + "偿还本金和利息将占用发行人资金。", borrowings.stream().map(Debt::reference).toList(), true);
        }
        if (flat.contains("尚未履行完毕的对外担保总额")) {
            if (guarantee == null) {
                return paragraph(original, "截至" + when + "，合并范围外担保余额及其占净资产的比例待补充。", List.of(), true);
            }
            return paragraph(original, "截至" + when + "，发行人合并范围外担保余额为"
                + String.format(Locale.ROOT, "%,.2f", guarantee) + "万元"
                + (guaranteeShare.isEmpty() ? "，占同期合并净资产的比例待补充" : "，占同期合并净资产的" + guaranteeShare)
                + "。如被担保人未按期足额偿付，发行人可能按担保协议承担代偿义务，影响现金流及偿债能力。",
                guaranteeRefs, guaranteeShare.isEmpty());
        }
        if (flat.contains("授信额度为") && flat.contains("已使用授信额度") && flat.contains("未使用授信额度")) {
            return paragraph(original, "截至" + when + "，发行人合并口径的授信总额、已使用额度及剩余额度待补充。"
                + "需核对银行授信台账或金融机构证明后判断剩余额度风险。", List.of(), true);
        }
        if (flat.contains("纳入合并报表范围内的二级子公司")) {
            String details = subsidiaryCount > 0 ? "，纳入合并报表范围的二级子公司共" + subsidiaryCount + "家"
                : "，纳入合并报表范围的二级子公司家数待补充";
            return paragraph(original, "截至" + when + details + "。如对子公司的管理出现问题，可能影响子公司经营效率，"
                + "并增加发行人的经营风险。", subsidiaries.stream().map(ProspectusRiskDisclosures::reference).toList(),
                subsidiaryCount <= 0);
        }
        if (!notice) return null;
        if (flat.startsWith("发行人涉及D.13表")) {
            return paragraph(original, "本期D.13表重要事项待补充。以下列示上期募集说明书记载的历史事项及本期核对项。", List.of(), true);
        }
        if (flat.contains("2022年第9次自律处分会议")) {
            return paragraph(original, "【历史事项，来源为上期募集说明书】" + text, List.of(), false);
        }
        if (flat.contains("签字注册会计师并未涉及此次处分")) {
            return paragraph(original, "上期募集说明书记载的审计机构及签字人员说明仅对应原披露期间。历史事项对本期发行的影响待补充。",
                List.of(), true);
        }
        if (flat.contains("2022年1-6月财务报表") && flat.contains("同比下降超30%")) {
            return paragraph(original, "上期募集说明书披露过2022年上半年同比变动事项。本期是否触发对应披露条件待补充，"
                + "须核对适用的同口径可比期间数据及差异原因。", List.of(), true);
        }
        if (flat.startsWith("上述事项不会对发行人生产经营和偿债能力构成重大不利影响")) {
            return paragraph(original, "本期事项对发行人经营、偿债能力及本次发行的影响待补充。", List.of(), true);
        }
        if (flat.contains("未涉及D.4表") && flat.contains("D.17表")) {
            return paragraph(original, "本期D.4表所涉重大资产重组及D.17表所涉股权委托管理事项待补充，须以本期重要事项核查材料确认。",
                List.of(), true);
        }
        return null;
    }

    private static LocalDate reportDate(String file) {
        var match = REPORT.matcher(file);
        if (!file.toLowerCase(Locale.ROOT).endsWith(".pdf") || !match.find()) return null;
        int year = Integer.parseInt(match.group(1));
        return match.group(2).equals("半年度") ? LocalDate.of(year, 6, 30) : LocalDate.of(year, 12, 31);
    }

    private void addDebt(List<Source> report, String start, String name) {
        int remaining = 0;
        for (Source source : report) {
            for (String line : source.text().lines().filter(value -> !value.isBlank()).toList()) {
                String flat = compact(line);
                if (flat.contains(start)) remaining = 22;
                if (remaining == 0) continue;
                remaining--;
                if (!flat.startsWith("合计")) continue;
                var amounts = AMOUNT.matcher(line).results().map(m -> decimal(m.group())).toList();
                if (amounts.size() == 2) {
                    borrowings.add(new Debt(name, amounts.get(0), amounts.get(1), reference(source) + " · " + name + "附注合计"));
                }
                return;
            }
        }
    }

    private static BigDecimal outsideGuarantee(List<Source> evidence, List<Source> report, int year, List<String> refs) {
        for (Source sheet : evidence) {
            if (!sheet.fileName().contains(year + "1231") || !sheet.location().contains("附表五 或有事项")) continue;
            String heading = "对合并范围外其他企业的担保事项";
            int index = sheet.text().indexOf(heading);
            if (index < 0) continue;
            var subtotal = OUTSIDE.matcher(sheet.text().substring(index));
            if (!subtotal.find()) continue;
            BigDecimal amount = decimal(subtotal.group(1));
            for (Source page : report) {
                if (!page.text().contains("担保贷款余额")) continue;
                for (String line : page.text().lines().toList()) {
                    if (!compact(line).startsWith("小计")) continue;
                    var token = AMOUNT.matcher(line);
                    if (token.find() && decimal(token.group()).compareTo(amount.movePointRight(4)) == 0) {
                        refs.add(reference(sheet) + " · 合并范围外担保小计");
                        refs.add(reference(page) + " · 担保事项小计");
                        return amount;
                    }
                }
            }
        }
        return null;
    }

    private static String compact(String text) {
        return text.replaceAll("\\s+", "").replace('（', '(').replace('）', ')');
    }

    private static int pageNumber(String location) {
        var match = PAGE.matcher(location);
        return match.find() ? Integer.parseInt(match.group(1)) : Integer.MAX_VALUE;
    }

    private static BigDecimal decimal(String amount) {
        return new BigDecimal(amount.replace(",", ""));
    }

    private static String wan(BigDecimal amount) {
        return String.format(Locale.ROOT, "%,.2f", amount.movePointLeft(4));
    }

    private static String reference(Source source) {
        return source.fileName() + " · " + source.location();
    }

    private static Block paragraph(Block original, String text, List<String> refs, boolean missing) {
        return new Block(original.id(), original.kind(), text, null, missing, "", refs, original.outlineLevel());
    }
}
