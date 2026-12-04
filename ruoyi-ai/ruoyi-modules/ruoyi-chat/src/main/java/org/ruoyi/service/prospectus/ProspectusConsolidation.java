package org.ruoyi.service.prospectus;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.ruoyi.service.prospectus.ProspectusContent.Source;

/** Reads the appendix's subsidiary roster without borrowing fields from the old prospectus. */
final class ProspectusConsolidation {
    private static final Pattern REPORT_YEAR = Pattern.compile("(20\\d{2})\\s*(?:年\\s*)?年度(?:报告|[^\\n]{0,24}(?:审计|年报))");
    private static final Pattern PAGE = Pattern.compile("^第\\s*(\\d+)\\s*页");
    private static final String AMOUNT = "(?:[0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)\\.[0-9]{2}";
    private static final Pattern VALUES = Pattern.compile(
        "(?:(" + AMOUNT + ")\\s+)?([0-9]{1,3}\\.[0-9]{2}%)\\s+[0-9]{1,3}\\.[0-9]{2}%"
            + "\\s+[0-9]{1,3}\\.[0-9]{2}%\\s+" + AMOUNT + "\\s+[1-4]\\s*$");
    private static final Pattern NAME = Pattern.compile("[\\p{IsHan}A-Za-z0-9·&（）()－-]+");
    private static final Pattern LEVEL = Pattern.compile("[一二三四五六七八九十0-9]+级");
    private static final Pattern FOREIGN_CAPITAL = Pattern.compile("(" + AMOUNT + ")（美\\s*$");

    record Roster(List<List<String>> rows, List<String> references) {
        boolean verified() {
            return !rows.isEmpty();
        }
    }

    private record RowValues(String capital, String ratio, String type) { }

    static Roster read(List<Source> sources, int year) {
        List<Source> starts = sources.stream().filter(source -> {
            var report = REPORT_YEAR.matcher(source.fileName());
            String text = compact(source.text());
            return report.find() && Integer.toString(year).equals(report.group(1))
                && text.contains("企业合并及合并财务报表") && text.contains("子企业情况")
                && text.contains(year + "年12月31日");
        }).toList();
        List<String> references = new ArrayList<>();
        List<List<String>> verified = List.of();
        boolean conflict = false;
        for (Source first : starts) {
            var index = PAGE.matcher(first.location());
            if (!index.find()) continue;
            int number = Integer.parseInt(index.group(1));
            String material = first.reference().replaceFirst("-[0-9]+$", "");
            List<Source> pages = new ArrayList<>();
            for (int page = number; page <= number + 6; page++) {
                int expected = page;
                Source next = sources.stream().filter(s -> s.fileName().equals(first.fileName())
                        && s.reference().replaceFirst("-[0-9]+$", "").equals(material)
                        && isPage(s, expected))
                    .findFirst().orElse(null);
                if (next == null) break;
                pages.add(next);
                if (compact(next.text()).contains("取得方式：1") || compact(next.text()).contains("取得方式;1")
                    || compact(next.text()).contains("合并财务报表重要项目注释")) break;
            }
            pages.forEach(s -> references.add(s.fileName() + " · " + s.location()));
            if (pages.stream().anyMatch(s -> s.location().contains("OCR"))) continue;
            List<List<String>> rows = parse(pages);
            if (!rows.isEmpty()) {
                conflict |= !verified.isEmpty() && !verified.equals(rows);
                verified = rows;
            }
        }
        return new Roster(conflict ? List.of() : verified, references.stream().distinct().toList());
    }

    private static boolean isPage(Source source, int page) {
        var matcher = PAGE.matcher(source.location());
        return matcher.find() && Integer.toString(page).equals(matcher.group(1));
    }

    private static List<List<String>> parse(List<Source> pages) {
        List<List<String>> result = new ArrayList<>();
        boolean ended = false;
        String legend = compact(String.join("", pages.stream().map(Source::text).toList()));
        for (Source page : pages) {
            List<String> lines = page.text().lines().toList();
            int header = 0;
            while (header < lines.size() && !lines.get(header).contains("企业名称")) header++;
            if (header == 0 || header + 2 >= lines.size()) return List.of();
            String top = lines.get(header - 1);
            String middle = lines.get(header);
            int name = middle.indexOf("企业名称");
            int level = top.indexOf("级", name + 4);
            int type = top.indexOf("企业类", level + 1);
            int register = top.indexOf("注册", type + 3);
            String headings = compact(String.join("", lines.subList(Math.max(0, header - 3), header + 3)));
            if (name < 1 || level <= name || type <= level || register <= type
                || !headings.contains("实收资") || !headings.contains("认缴") || !headings.contains("实缴")
                || !headings.contains("万元") || !headings.contains("表决权")) return List.of();
            List<String> names = new ArrayList<>();
            List<String> levels = new ArrayList<>();
            List<RowValues> values = new ArrayList<>();
            String namePart = "";
            String levelPart = "";
            for (int lineNumber = header + 3; lineNumber < lines.size(); lineNumber++) {
                String line = lines.get(lineNumber);
                if (line.strip().startsWith("注：") || compact(line).contains("合并财务报表重要项目注释")) {
                    ended = true;
                    break;
                }
                String fragment = column(line, name, level);
                if (!fragment.isEmpty() && NAME.matcher(fragment).matches()) {
                    namePart += fragment;
                    if (namePart.endsWith("公司") || namePart.endsWith("合伙）") || namePart.endsWith("合伙)")) {
                        names.add(namePart);
                        namePart = "";
                    }
                }
                fragment = column(line, level, type);
                if (fragment.matches("[一二三四五六七八九十0-9级]+")) {
                    levelPart += fragment;
                    if (LEVEL.matcher(levelPart).matches()) {
                        levels.add(levelPart);
                        levelPart = "";
                    }
                }
                String serial = column(line, 0, name);
                if (!serial.matches("[0-9]{1,4}")) continue;
                if (Integer.parseInt(serial) != result.size() + values.size() + 1) return List.of();
                var matcher = VALUES.matcher(line.substring(Math.min(register, line.length())));
                if (!matcher.find()) return List.of();
                String capital = matcher.group(1);
                if (capital == null && lineNumber > 0 && lineNumber + 1 < lines.size()) {
                    var currency = FOREIGN_CAPITAL.matcher(lines.get(lineNumber - 1));
                    if (currency.find() && lines.get(lineNumber + 1).strip().endsWith("元）")) {
                        capital = currency.group(1) + "（美元）";
                    }
                }
                String typeCode = column(line, type, register);
                String enterpriseType = switch (typeCode) {
                    case "1" -> "境内非金融子企业";
                    case "2" -> "境内金融子企业";
                    case "3" -> "境外子企业";
                    case "4" -> "事业单位";
                    case "5" -> "基建单位";
                    default -> "待补充";
                };
                if (!legend.contains(typeCode + "." + enterpriseType)
                    && !legend.contains(typeCode + "．" + enterpriseType)) enterpriseType = "待补充";
                values.add(new RowValues(capital == null ? "待补充" : capital, matcher.group(2), enterpriseType));
            }
            if (values.size() != names.size() || values.size() != levels.size()
                || !namePart.isEmpty() || !levelPart.isEmpty()) return List.of();
            for (int i = 0; i < values.size(); i++) {
                RowValues row = values.get(i);
                result.add(List.of(Integer.toString(result.size() + 1), names.get(i), levels.get(i),
                    row.type(), row.capital(), row.ratio()));
            }
        }
        long names = result.stream().map(row -> Normalizer.normalize(row.get(1), Normalizer.Form.NFKC)).distinct().count();
        return ended && names == result.size() ? List.copyOf(result) : List.of();
    }

    private static String column(String line, int from, int to) {
        return line.substring(Math.min(from, line.length()), Math.min(to, line.length())).strip();
    }

    private static String compact(String value) {
        return value.replaceAll("\\s+", "");
    }
}
