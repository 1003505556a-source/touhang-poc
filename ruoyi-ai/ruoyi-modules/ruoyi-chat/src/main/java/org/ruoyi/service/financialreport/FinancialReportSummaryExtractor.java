package org.ruoyi.service.financialreport;

import org.ruoyi.common.core.utils.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从多维 Markdown 报告中提取管理列表所需的稳定摘要字段。
 *
 * <p>模型输出存在轻微措辞差异，因此提取器接受常见同义写法；无法可靠提取时明确返回
 * “未披露”，不臆造财务数据。</p>
 */
final class FinancialReportSummaryExtractor {

    private static final String PERCENT = "([+＋-－]?\\d+(?:\\.\\d+)?\\s*%)";
    private static final String AMOUNT = "([+＋-－]?[\\d,.]+\\s*(?:万亿元|亿元|万元|元|万|亿))";
    private static final String DAYS = "(\\d+(?:\\.\\d+)?\\s*天)";
    private static final Pattern COMPANY_HEADING = Pattern.compile(
        "(?m)^#\\s*(.+?)(?:\\s+20\\d{2}\\s*年?)?(?:专业)?财报分析\\s*$"
    );
    private static final Pattern PERIOD = Pattern.compile(
        "(20\\d{2}年(?:年度|半年度|第一季度|第三季度|一季报|三季报)?)"
    );

    private FinancialReportSummaryExtractor() {
    }

    static Summary extract(String fileName, String reportContent) {
        String content = StringUtils.defaultIfBlank(reportContent, "");
        return new Summary(
            companyName(fileName, content),
            growthRate(content, "(?:营业收入|营收)",
                "(?:营业收入|营收)[^。；\\n]{0,100}?(?:同比|增长|增速)[^。；\\n]{0,20}?" + PERCENT,
                "(?:营业收入|营收)[^。；\\n]{0,80}?[（(]" + PERCENT + "[）)]"),
            growthRate(content, "(?:扣非归母净利润|扣非净利润|扣除非经常性损益后的?归母净利润)",
                "(?:扣非归母净利润|扣非净利润|扣除非经常性损益后的?归母净利润)[^。；\\n]{0,100}?(?:同比|增长|增速)[^。；\\n]{0,20}?" + PERCENT,
                "(?:扣非归母净利润|扣非净利润)[^。；\\n]{0,80}?[（(]" + PERCENT + "[）)]"),
            firstMatch(content,
                "(?:加权平均净资产收益率|加权\\s*ROE)[^。；\\n]{0,40}?" + PERCENT,
                "ROE[^。；\\n]{0,30}?(?:维持|为|达到|至)?[^。；\\n]{0,10}?" + PERCENT),
            firstMatch(content,
                "资产负债率[^。；\\n]{0,60}?(?:降至|升至|为|达到)\\s*" + PERCENT,
                "资产负债率[^。；\\n]{0,60}?" + PERCENT),
            firstMatch(content,
                "经营活动产生的现金流量净额[^。；\\n]{0,30}?(?:为|达到|约)?\\s*" + AMOUNT,
                "经营现金流(?:净额)?[^。；\\n]{0,30}?(?:为|达到|约)?\\s*" + AMOUNT),
            turnoverDays(content),
            riskTags(content),
            dueDiligenceRating(content),
            reportPeriod(fileName, content)
        );
    }

    private static String companyName(String fileName, String content) {
        Matcher heading = COMPANY_HEADING.matcher(content);
        if (heading.find()) {
            String value = cleanCompanyCandidate(heading.group(1));
            if (!value.isEmpty()) {
                return trim(value, 255);
            }
        }
        String value = cleanCompanyCandidate(StringUtils.defaultIfBlank(fileName, "未知企业"));
        return trim(value.isEmpty() ? "未知企业" : value, 255);
    }

    private static String cleanCompanyCandidate(String source) {
        return source
            .replaceFirst("(?i)\\.pdf$", "")
            .replaceFirst("[_-]?全页图片版$", "")
            .replaceFirst("[_-]?20\\d{2}年?(?:年度|半年度|第一季度|第三季度)?报告$", "")
            .replaceFirst("[_-]?(?:年度|半年度|第一季度|第三季度)报告$", "")
            .replaceFirst("[_-]?财务分析报告$", "")
            .trim();
    }

    private static String reportPeriod(String fileName, String content) {
        String source = StringUtils.defaultIfBlank(fileName, "") + "\n" + content.substring(0, Math.min(content.length(), 1200));
        Matcher matcher = PERIOD.matcher(source);
        return matcher.find() ? matcher.group(1) : "未披露";
    }

    private static String turnoverDays(String content) {
        String inventory = firstMatch(content,
            "存货周转天数[^。；\\n]{0,50}?(?:跳升至|升至|达到|为)\\s*" + DAYS,
            "存货周转天数[^。；\\n]{0,50}?" + DAYS);
        String receivable = firstMatch(content,
            "(?:应收账款|应收)周转天数[^。；\\n]{0,50}?(?:跳升至|升至|达到|为)\\s*" + DAYS,
            "(?:应收账款|应收)周转天数[^。；\\n]{0,50}?" + DAYS);
        if ("未披露".equals(inventory) && "未披露".equals(receivable)) {
            return "未披露";
        }
        return "存货 " + inventory + " / 应收 " + receivable;
    }

    private static String riskTags(String content) {
        int start = Math.max(content.indexOf("风险提示"), content.indexOf("风险矩阵"));
        if (start < 0) {
            return "未披露";
        }
        String section = content.substring(start, Math.min(content.length(), start + 2200));
        String[] lines = section.split("\\R");
        Set<String> tags = new LinkedHashSet<>();
        for (String line : lines) {
            String clean = line.replaceFirst("^\\s*[-*#]+\\s*", "").trim();
            if (!clean.matches(".*(?:P[123]级?|高风险|中风险|低风险|预警).*") || clean.length() < 4) {
                continue;
            }
            if (clean.contains("|")) {
                String[] cells = clean.split("\\|");
                for (int i = 0; i < cells.length - 1; i++) {
                    if (cells[i].trim().matches("P[123]级?")) {
                        addRiskItems(tags, cells[i + 1]);
                        break;
                    }
                }
                if (tags.size() >= 5) {
                    return String.join("、", tags);
                }
                continue;
            }
            clean = clean.replaceFirst("^.*?(?:P[123]级?|高风险|中风险|低风险)[：:]?\\s*", "")
                .replaceAll("\\[第\\d+页]", "")
                .replaceAll("[。；].*$", "")
                .trim();
            addRiskItems(tags, clean);
            if (tags.size() >= 5) {
                return String.join("、", tags);
            }
        }
        return tags.isEmpty() ? "未披露" : String.join("、", tags);
    }

    private static void addRiskItems(Set<String> tags, String source) {
        String clean = source.replaceAll("\\[第\\d+页]", "")
            .replaceAll("[。；].*$", "").trim();
        for (String item : clean.split("[、,，；;]") ) {
            String tag = item.replaceFirst("[（(].*$", "").trim();
            if (!tag.isEmpty() && !tag.matches("^-+$")) {
                tags.add(trim(tag, 40));
                if (tags.size() >= 5) {
                    return;
                }
            }
        }
    }

    private static String growthRate(String content, String metric, String... fallbackRegexes) {
        Matcher directional = Pattern.compile(
            metric + "[^。；\\n]{0,100}?(同比)?\\s*(增长|上升|增加|下降|下滑|减少|增速|增幅)"
                + "[^。；\\n]{0,20}?" + PERCENT,
            Pattern.CASE_INSENSITIVE
        ).matcher(content);
        if (directional.find()) {
            String direction = directional.group(2);
            String value = directional.group(3).replaceAll("\\s+", "")
                .replace('＋', '+').replace('－', '-');
            if (direction.matches("下降|下滑|减少") && !value.startsWith("-") && !value.startsWith("+")) {
                return "-" + value;
            }
            return trim(value, 128);
        }
        return firstMatch(content, fallbackRegexes);
    }

    private static String dueDiligenceRating(String content) {
        String explicit = firstMatch(content,
            "(?:尽调综合评级|投资就绪度|尽调评级)[：:]?\\s*([^。；\\n]{2,30})");
        if (!"未披露".equals(explicit)) {
            return trim(explicit, 64);
        }
        for (String level : List.of("建议进入专项尽调", "满足条件后推进", "持续观察", "暂缓")) {
            if (content.contains(level)) {
                return level;
            }
        }
        String score = firstMatch(content, "综合评分[：:]?\\s*(\\d+(?:\\.\\d+)?\\s*/\\s*10)");
        return "未披露".equals(score) ? "未评级" : "财务评分 " + score;
    }

    private static String firstMatch(String content, String... regexes) {
        List<String> candidates = new ArrayList<>();
        for (String regex : regexes) {
            Matcher matcher = Pattern.compile(regex, Pattern.CASE_INSENSITIVE).matcher(content);
            if (matcher.find()) {
                for (int group = 1; group <= matcher.groupCount(); group++) {
                    String value = matcher.group(group);
                    if (value != null && !value.isBlank()) {
                        candidates.add(value.replaceAll("\\s+", "").replace('＋', '+').replace('－', '-'));
                    }
                }
            }
        }
        return candidates.isEmpty() ? "未披露" : trim(candidates.get(0), 128);
    }

    private static String trim(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    record Summary(
        String companyName,
        String revenueGrowth,
        String adjustedNetProfitGrowth,
        String weightedRoe,
        String debtAssetRatio,
        String operatingCashFlow,
        String inventoryReceivableTurnoverDays,
        String coreRiskTags,
        String dueDiligenceRating,
        String reportPeriod
    ) {
    }
}
