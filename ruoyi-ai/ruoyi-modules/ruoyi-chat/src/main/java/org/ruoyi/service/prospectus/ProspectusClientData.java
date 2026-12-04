package org.ruoyi.service.prospectus;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.ruoyi.service.prospectus.ProspectusContent.Passage;
import static org.ruoyi.service.prospectus.ProspectusContent.Source;

final class ProspectusClientData {
    private static final int INDEX_VERSION = 1;
    private static final int MAX_FRAGMENTS = 40;
    private static final int FRAGMENT_SIZE = 480;
    private static final int PROMPT_BUDGET = 15_000;
    private static final List<String> IDENTITY = List.of(
        "发行人", "公司名称", "审计报告", "年度", "半年度", "编制单位", "统一社会信用代码");
    private static final List<List<String>> RISK = List.of(
        List.of("本期定向", "发行金额", "发行期限", "票面利率", "定向投资人", "转让", "付息", "兑付", "评级"),
        List.of("应收账款", "其他应收款", "前五名", "账龄", "坏账准备", "期后回款", "应收款项"),
        List.of("存货", "开发成本", "合同资产", "土地开发", "在产品", "跌价准备"),
        List.of("经营活动现金流量", "经营现金流", "筹资活动", "投资活动", "现金及现金等价物", "货币资金"),
        List.of("一年内到期", "短期借款", "长期借款", "应付债券", "有息债务", "债务余额", "到期结构"),
        List.of("对外担保", "担保余额", "受限资产", "所有权或使用权受到限制", "抵押", "质押", "担保"),
        List.of("财务费用", "利息费用", "资本化利息", "外币货币性", "外汇", "永续债", "套期"),
        List.of("营业收入", "营业成本", "净利润", "毛利率", "主营业务", "前五大客户", "项目进度", "诉讼", "政策"));
    private static final List<List<String>> ISSUER = List.of(
        List.of("注册资本", "实收资本", "实缴资本", "法定代表人", "注册地址", "统一社会信用代码", "设立", "经营范围"),
        List.of("历史沿革", "增资", "改制", "重组", "股权变更", "工商登记"),
        List.of("持股比例", "控股股东", "实际控制人", "出资人", "股东", "股权"),
        List.of("组织结构", "董事会", "监事会", "高级管理人员", "总经理", "章程", "独立经营"),
        List.of("子公司", "合并范围", "参股", "权益投资", "投资设立"),
        List.of("主营业务", "营业收入", "营业成本", "毛利润", "毛利率", "业务板块", "经营活动现金"),
        List.of("在建工程", "拟建", "项目进度", "建设进度", "总投资", "投资计划", "已完工"),
        List.of("地区生产总值", "统计公报", "区域经济", "行业", "财政收入", "地区经济"));

    record Fragment(String location, String text) {}
    record Index(int version, Fragment opening, List<Fragment> risk, List<Fragment> issuer) {
        boolean current() {
            return version == INDEX_VERSION && opening != null && risk != null && issuer != null;
        }
    }
    record Material(long id, String name, Index index) {}

    private ProspectusClientData() {}

    static Index index(List<Passage> passages) {
        List<Fragment> candidates = new ArrayList<>();
        for (Passage passage : passages) {
            addCandidates(passage, candidates);
        }
        Fragment opening = passages.isEmpty() ? new Fragment("", "") :
            new Fragment(location(passages.get(0)), limit(passages.get(0).text().strip(), 360));
        return new Index(INDEX_VERSION, opening, rank(candidates, RISK), rank(candidates, ISSUER));
    }

    private static void addCandidates(Passage passage, List<Fragment> candidates) {
        List<String> lines = passage.text().lines().map(String::strip).filter(line -> !line.isEmpty()).toList();
        String heading = lines.stream().limit(4)
            .filter(line -> line.length() <= 88 && hits(line, IDENTITY) > 0).findFirst().orElse("");
        StringBuilder window = new StringBuilder();
        String previousLine = "";
        int count = 0;
        for (String line : lines) {
            if (line.length() > FRAGMENT_SIZE) {
                if (!window.isEmpty()) add(candidates, passage, heading, window.toString());
                window.setLength(0);
                count = 0;
                // Overlap so a financial label at a boundary stays with the following value.
                for (int start = 0; start < line.length(); start += FRAGMENT_SIZE - 70) {
                    add(candidates, passage, heading, limit(line.substring(start), FRAGMENT_SIZE));
                    if (line.length() - start <= FRAGMENT_SIZE) break;
                }
            } else {
                if (!window.isEmpty() && (count >= 5 || window.length() + line.length() > FRAGMENT_SIZE)) {
                    add(candidates, passage, heading, window.toString());
                    window.setLength(0);
                    count = 0;
                    if (previousLine.length() <= 112 && previousLine.length() + line.length() < FRAGMENT_SIZE) {
                        window.append(previousLine).append('\n');
                        count++;
                    }
                }
                window.append(line).append('\n');
                count++;
            }
            previousLine = line;
        }
        if (!window.isEmpty()) add(candidates, passage, heading, window.toString());
    }

    private static void add(List<Fragment> candidates, Passage passage, String heading, String text) {
        String block = text.strip();
        if (!block.isEmpty()) {
            candidates.add(new Fragment(location(passage), heading.isEmpty() || block.contains(heading) ?
                block : heading + "\n" + block));
        }
    }

    private static String location(Passage passage) {
        return passage.location() + (passage.method() != null && passage.method().contains("ocr") ? "（OCR）" : "");
    }

    private static List<Fragment> rank(List<Fragment> candidates, List<List<String>> topics) {
        List<List<Fragment>> ranked = topics.stream().map(topic -> candidates.stream()
            .filter(fragment -> hits(fragment.text(), topic) > 0)
            .sorted(Comparator.comparingInt((Fragment fragment) -> score(fragment.text(), topic)).reversed())
            .limit(8).toList()).toList();
        Set<Fragment> selected = new LinkedHashSet<>();
        for (int depth = 0; depth < 8 && selected.size() < MAX_FRAGMENTS; depth++) {
            for (List<Fragment> group : ranked) {
                if (depth < group.size()) selected.add(group.get(depth));
                if (selected.size() == MAX_FRAGMENTS) break;
            }
        }
        if (selected.isEmpty()) selected.addAll(candidates.stream().limit(5).toList());
        return List.copyOf(selected);
    }

    private static int hits(String text, List<String> terms) {
        int total = 0;
        for (String term : terms) {
            if (text.contains(term)) total++;
        }
        return total;
    }

    private static int score(String text, List<String> terms) {
        int digits = 0;
        for (int i = 0; i < text.length() && digits < 40; i++) {
            if (Character.isDigit(text.charAt(i))) digits++;
        }
        return hits(text, terms) * 50 + digits;
    }

    static List<Source> select(List<Material> materials, boolean risk) {
        List<Source> result = new ArrayList<>();
        int remaining = PROMPT_BUDGET;
        for (Material file : materials) {
            Fragment first = file.index().opening();
            if (first.text().isBlank()) continue;
            int size = Math.min(260, PROMPT_BUDGET / Math.max(1, materials.size() * 3));
            Source source = source(file, first, 0, size);
            remaining = append(result, source, remaining);
        }
        for (int round = 0; round < MAX_FRAGMENTS && remaining > 100; round++) {
            for (Material file : materials) {
                List<Fragment> snippets = risk ? file.index().risk() : file.index().issuer();
                if (round >= snippets.size()) continue;
                Fragment fragment = snippets.get(round);
                if (fragment.equals(file.index().opening())) continue;
                remaining = append(result, source(file, fragment, round + 1, FRAGMENT_SIZE + 90), remaining);
            }
        }
        return result;
    }

    private static int append(List<Source> result, Source source, int remaining) {
        int cost = source.text().length() + source.fileName().length() + source.location().length() + 65;
        if (!source.text().isBlank() && cost <= remaining) {
            result.add(source);
            return remaining - cost;
        }
        return remaining;
    }

    private static Source source(Material file, Fragment snippet, int index, int limit) {
        return new Source("M" + file.id() + "-" + index, file.name(), snippet.location(), limit(snippet.text(), limit));
    }

    private static String limit(String text, int limit) {
        if (text.length() <= limit) return text;
        int end = limit;
        if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1))) end--;
        return text.substring(0, end);
    }
}
