package org.ruoyi.service.prospectus;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import java.util.regex.Pattern;

import static org.ruoyi.service.prospectus.ProspectusContent.Source;

final class ProspectusReceivableDetails {
    private static final Pattern PAGE = Pattern.compile("^第\\s*(\\d+)\\s*页");
    private static final String MONEY = "(?:[0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)\\.[0-9]{2}";
    private static final Pattern ROW = Pattern.compile("^(.+?)\\s{2,}(" + MONEY + ")\\s{2,}([0-9]{1,3}\\.[0-9]{2})(?:\\s{2,}" + MONEY + ")?$");
    private static final Pattern TOPIC = Pattern.compile("^\\d+[.、．]按欠款方归集的期末余额前五名的应收账款情况$");

    record Result(List<List<String>> rows, List<String> sources) { }

    static Result read(List<Source> sources, int year) {
        var reports = new TreeMap<String, TreeMap<Integer, Source>>();
        for (var source : sources) {
            var page = PAGE.matcher(source.location());
            if (ProspectusChapterSix.reportYear(source.fileName()) != year || !page.find()) continue;
            String file = source.reference().replaceFirst("-[0-9]+$", "");
            reports.computeIfAbsent(file, ignored -> new TreeMap<>()).put(Integer.parseInt(page.group(1)), source);
        }
        var accepted = new ArrayList<Result>();
        for (var report : reports.values()) {
            var result = readReport(report, year);
            if (result != null) accepted.add(result);
        }
        if (accepted.isEmpty() || accepted.stream().anyMatch(candidate -> !candidate.rows().equals(accepted.get(0).rows()))) {
            return new Result(List.of(), List.of());
        }
        return new Result(accepted.get(0).rows(), accepted.stream().flatMap(r -> r.sources().stream()).distinct().toList());
    }

    private static Result readReport(TreeMap<Integer, Source> pages, int year) {
        Source unit = null;
        boolean consolidated = false;
        boolean selected = false;
        boolean heading = false;
        int start = 0;
        var rows = new ArrayList<List<String>>();
        var references = new java.util.LinkedHashSet<String>();
        BigDecimal sum = BigDecimal.ZERO;
        for (var entry : pages.entrySet()) {
            var source = entry.getValue();
            if (selected && (entry.getKey() > start + 1 || source.location().contains("OCR"))) return null;
            if (source.location().contains("OCR")) {
                consolidated = false;
                continue;
            }
            for (String line : source.text().lines().toList()) {
                String clean = line.replaceAll("\\s+", "");
                if (clean.contains("本附注金额单位均为人民币元")) unit = source;
                if (clean.matches("^[一二三四五六七八九十]+[、.]合并财务报表(?:主要|重要)项目(?:注释|附注)$")) consolidated = true;
                if (clean.matches("^[一二三四五六七八九十]+[、.](?:母公司|关联方|其他重要事项|承诺及或有事项).*")) consolidated = false;
                if (consolidated && unit != null && TOPIC.matcher(clean).matches()
                    && source.text().replaceAll("\\s+", "").contains(year + "年12月31日")) {
                    selected = true;
                    start = entry.getKey();
                    references.add(ref(unit));
                }
                if (!selected) continue;
                if (clean.startsWith("债务人名称") && clean.contains("账面余额")) heading = true;
                if (clean.matches("^[（(][一二三四五六七八九十]+[）)].+") || !consolidated) return null;
                if (!heading) continue;
                var row = ROW.matcher(line.strip());
                if (!row.matches()) continue;
                String name = row.group(1).replaceAll("\\s+", "");
                BigDecimal amount = new BigDecimal(row.group(2).replace(",", ""));
                BigDecimal ratio = new BigDecimal(row.group(3));
                if (ratio.compareTo(BigDecimal.valueOf(100)) > 0 || amount.signum() <= 0) return null;
                references.add(ref(source));
                if (name.equals("合计")) {
                    if (rows.size() != 5 || sum.compareTo(amount) != 0) return null;
                    rows.add(List.of(name, "—", wan(amount), row.group(3), "—", "—"));
                    return new Result(List.copyOf(rows), List.copyOf(references));
                }
                if (rows.size() >= 5 || rows.stream().anyMatch(r -> r.get(0).equals(name))) return null;
                rows.add(List.of(name, "待核", wan(amount), row.group(3), "待核", "待核"));
                sum = sum.add(amount);
            }
        }
        return null;
    }

    private static String wan(BigDecimal value) {
        return String.format(Locale.ROOT, "%,.2f", value.movePointLeft(4));
    }

    private static String ref(Source source) {
        return source.fileName() + " · " + source.location();
    }
}
