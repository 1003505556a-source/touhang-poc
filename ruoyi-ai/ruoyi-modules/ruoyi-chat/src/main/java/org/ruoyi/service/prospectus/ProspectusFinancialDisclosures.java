package org.ruoyi.service.prospectus;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Pattern;

import static org.ruoyi.service.prospectus.ProspectusContent.Block;
import static org.ruoyi.service.prospectus.ProspectusContent.Source;

final class ProspectusFinancialDisclosures {
    static final String AUDIT = "注册会计师对发行人财务报告的审计意见";
    static final String BASIS = "发行人近年财务报告适用的编制基础";
    static final String POLICY = "发行人近年会计政策和会计估计变更";
    static final String NOTE = "财务报告原文核对";
    private static final Pattern OPINION = Pattern.compile(
        "(?:^|[\\r\\n])\\s*[一二三四五六]\\s*[、.．]\\s*((?:保留|否定|无法表示)?审\\s*计\\s*意\\s*见).*?(?=[\\r\\n]\\s*[一二三四五六]\\s*[、.．]|\\z)",
        Pattern.DOTALL);
    private static final Pattern REPORT_NUMBER = Pattern.compile(
        "[\\p{IsHan}]{2,12}审字[\\[〔【(]20\\d{2}[]〕】)]第[\\d-]+号");
    private static final Pattern FIRM = Pattern.compile("[\\p{IsHan}]{2,24}会计师事务所(?:\\(特殊普通合伙\\))?");
    private static final Pattern POLICY_NO_IMPACT = Pattern.compile(
        "本公司执行(《企业会计准则解释第\\d+号》)未对([^。；]{2,80})产生影响");
    private static final Pattern PAGE = Pattern.compile("^第\\s*(\\d+)\\s*页");
    private final List<Source> sources;
    private final List<Integer> years;

    ProspectusFinancialDisclosures(List<Source> sources, List<Integer> years) {
        this.sources = sources;
        this.years = years;
    }

    Block write(Block target, String section) {
        Function<Source, String> extract = switch (section) {
            case AUDIT -> this::opinion;
            case BASIS -> ProspectusFinancialDisclosures::basis;
            default -> ProspectusFinancialDisclosures::policy;
        };
        List<String> paragraphs = new ArrayList<>();
        List<String> refs = new ArrayList<>();
        List<String> gaps = new ArrayList<>();
        for (int year : years.stream().sorted().toList()) {
            var matches = sources.stream().filter(s -> ProspectusChapterSix.reportYear(s.fileName()) == year)
                .map(s -> new Finding(s, extract.apply(s))).filter(f -> !f.text().isBlank()).toList();
            var values = matches.stream().map(Finding::text).distinct().toList();
            if (values.size() == 1) {
                String value = values.get(0);
                var pages = new ArrayList<>(matches.stream().map(Finding::source).toList());
                if (POLICY.equals(section) && !value.contains("本期无会计估计变更。")) {
                    for (Finding finding : matches) {
                        Source continuation = adjacent(finding.source(), 1);
                        if (continuation == null) continue;
                        String next = compact(continuation.text());
                        if (next.contains("前期会计差错更正") && next.contains("无会计估计变更事项")) {
                            value += policyNegatives(next);
                            pages.add(continuation);
                            break;
                        }
                    }
                }
                if (AUDIT.equals(section)) {
                    for (Finding finding : matches) {
                        Source firmPage = firmPage(finding.source());
                        if (firmPage != null) pages.add(firmPage);
                    }
                }
                paragraphs.add(year + "年度，" + value);
                pages.stream().map(s -> s.fileName() + " · " + s.location()).distinct().forEach(refs::add);
            } else {
                gaps.add(year + "年度" + (values.isEmpty() ? "缺少可核实原文" : "存在不同披露，需核对正式原件"));
            }
        }
        return new Block(target.id(), "text", paragraphs.isEmpty() ? "待补充" : String.join("\n", paragraphs), null,
            !gaps.isEmpty(), NOTE + "：" + (gaps.isEmpty() ? "按各年度正式报告取证。" : String.join("；", gaps)),
            List.copyOf(refs), target.outlineLevel());
    }

    private String opinion(Source source) {
        var section = OPINION.matcher(source.text());
        if (!section.find()) return "";
        String text = compact(section.group());
        if (!text.contains(ProspectusChapterSix.reportYear(source.fileName()) + "年")) return "";
        String title = compact(section.group(1));
        String opinion = switch (title) {
            case "保留审计意见" -> text.contains("除") && text.contains("影响") ? "保留意见" : "";
            case "否定审计意见" -> text.contains("未能") ? "否定意见" : "";
            case "无法表示审计意见" -> text.contains("不发表意见") || text.contains("无法获取") ? "无法表示意见" : "";
            default -> text.contains("我们认为") && text.contains("在所有重大方面")
                && (text.contains("公允反映") || source.location().contains("OCR") && text.contains("公人允反映"))
                && !text.contains("除") && !text.contains("未能") ? "无保留意见" : "";
        };
        if (opinion.isEmpty()) return "";
        String page = compact(source.text());
        var number = REPORT_NUMBER.matcher(page);
        Source firmPage = firmPage(source);
        String auditor = firmPage == null ? "" : firmName(firmPage);
        return "发行人年度财务报表经审计，" + (auditor.isEmpty() ? "审计机构" : auditor)
            + "出具了" + opinion + "的审计报告"
            + (number.find() ? "（" + number.group() + "）" : "") + "。";
    }

    private Source adjacent(Source source, int offset) {
        var page = PAGE.matcher(source.location());
        if (!page.find()) return null;
        int number = Integer.parseInt(page.group(1)) + offset;
        String material = source.reference().replaceFirst("-[0-9]+$", "");
        return sources.stream().filter(candidate -> {
            var location = PAGE.matcher(candidate.location());
            return candidate.fileName().equals(source.fileName())
                && candidate.reference().replaceFirst("-[0-9]+$", "").equals(material)
                && location.find() && location.group(1).equals(Integer.toString(number));
        }).findFirst().orElse(null);
    }

    private Source firmPage(Source opinion) {
        Source cover = adjacent(opinion, -1);
        var number = REPORT_NUMBER.matcher(compact(opinion.text()));
        if (cover != null && number.find() && compact(cover.text()).contains(number.group()) && !firmName(cover).isEmpty()) {
            return cover;
        }
        if (!firmName(opinion).isEmpty()) return opinion;
        for (int offset = 1; offset <= 2; offset++) {
            Source next = adjacent(opinion, offset);
            if (next != null && compact(next.text()).contains("中国注册会计师") && !firmName(next).isEmpty()) return next;
        }
        return null;
    }

    private static String firmName(Source source) {
        return source.text().lines().limit(12).map(ProspectusFinancialDisclosures::compact).map(FIRM::matcher)
            .filter(java.util.regex.Matcher::find).map(java.util.regex.Matcher::group).findFirst().orElse("");
    }

    private static String basis(Source source) {
        String page = compact(source.text());
        int start = page.indexOf("财务报表的编制基础");
        if (start < 0) start = page.indexOf("财务报表编制基础");
        int end = page.indexOf("遵循企业会计准则的声明", start);
        if (start < 0 || end < 0) return "";
        String section = page.substring(start, end);
        if (!section.contains("持续经营") || !section.contains("实际发生的交易和事项")
            || !section.contains("企业会计准则") || section.contains("不以持续经营")) return "";
        return "财务报表以持续经营为基础，根据实际发生的交易和事项，按照企业会计准则编制。";
    }

    private static String policy(Source source) {
        String page = compact(source.text());
        if (!page.contains("主要会计政策变更") || !page.contains("会计估计变更")) return "";
        var noImpact = POLICY_NO_IMPACT.matcher(page);
        String result;
        if (page.contains("本公司在报告期内无会计政策变更事项")) result = "财务报表附注披露本期无会计政策变更。";
        else if (noImpact.find()) result = "发行人执行" + noImpact.group(1) + "，对" + noImpact.group(2) + "无影响。";
        else return "";
        return result + policyNegatives(page);
    }

    private static String policyNegatives(String text) {
        return (text.contains("本公司在报告期内无会计估计变更事项") ? "本期无会计估计变更。" : "")
            + (text.contains("本公司在报告期内无前期重大事项调整事项") ? "本期无前期重大事项调整。" : "");
    }

    private static String compact(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKC).replaceAll("\\s+", "");
    }

    private record Finding(Source source, String text) { }
}
