package org.ruoyi.service.prospectus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import static org.ruoyi.service.prospectus.ProspectusContent.*;

final class ProspectusProjects {
    private static final Pattern CAPTION = Pattern.compile("^表\\s*5[-－](16|17|26)[：:].*");
    private static final Pattern NEXT_SECTION = Pattern.compile("^[（(]二[）)]\\s*拟建工程.*");
    private static final Pattern AUDIT_ROW = Pattern.compile(
        "(?m)^\\s*(\\S.*?)\\s+[\\d,]+\\.\\d{2}(?:\\s+[\\d,]+\\.\\d{2})+\\s*$");
    private static final Pattern MONEY = Pattern.compile("[\\d,]+\\.\\d{2}");
    private final Map<Integer, List<String>> sheet = new TreeMap<>();
    private final String workbook;
    private final Source audit;

    ProspectusProjects(List<Source> evidence) {
        var excel = evidence.stream().filter(s -> s.fileName().contains("已完工土地开发整理项目情况表")
            && s.location().startsWith("工作表 Sheet1 第 ")).toList();
        workbook = excel.isEmpty() ? "" : excel.get(0).fileName();
        excel.stream().filter(s -> workbook.equals(s.fileName())).forEach(s -> s.text().lines().forEach(line -> {
            String[] cells = line.split("\\s*\\|\\s*", -1);
            if (cells.length > 1 && cells[0].matches("\\d+")) {
                sheet.putIfAbsent(Integer.parseInt(cells[0]), List.of(cells).subList(1, cells.length));
            }
        }));
        audit = evidence.stream().filter(s -> s.fileName().contains("2024年度") && s.fileName().contains("审计")
            && s.text().replaceAll("\\s", "").contains("重要在建工程项目本期变动情况")
            && s.text().contains("宁海县互联网文创园")).findFirst().orElse(null);
    }

    static boolean projectCaption(String text) {
        return CAPTION.matcher(text.strip()).matches();
    }

    List<Block> apply(List<Block> original, List<Block> written) {
        Map<String, Integer> positions = new java.util.HashMap<>();
        for (int i = 0; i < written.size(); i++) positions.put(written.get(i).id(), i);
        List<Block> result = new ArrayList<>(written);
        for (int i = 0; i < original.size(); i++) {
            Block caption = original.get(i);
            var match = CAPTION.matcher(caption.text().strip());
            if (!match.matches()) continue;
            int table = i + 1;
            while (table < original.size() && original.get(table).text().startsWith("单位")) table++;
            if (table == original.size() || !original.get(table).table()) continue;
            String number = match.group(1);
            boolean completed = "16".equals(number);
            boolean construction = "26".equals(number);
            List<List<String>> rows = construction ? constructionRows(original.get(table)) : landRows(original.get(table), completed);
            if (rows.isEmpty()) continue;
            String source = construction ? audit.fileName() + " · " + audit.location() + " · 重要在建工程项目"
                : workbook + (completed ? " · Sheet1!A1:R57" : " · Sheet1!A60:R66");
            put(result, positions, original.get(table), "", rows, source);
            String captionText = caption.text().replace("2021年末", "2024年末");
            if (construction) captionText = "表5-26：截至2024年末发行人重要在建工程项目情况表（审计附注口径）";
            put(result, positions, caption, captionText, null, source);
            if (i > 0) {
                Block intro = original.get(i - 1);
                if (construction && intro.text().contains("主要在建项目")) {
                    put(result, positions, intro, "截至2024年末，审计附注列示的重要在建工程如下。在开发土地整理项目详见表5-17。", null, source);
                } else if (completed && intro.text().contains("具体项目情况如下")) {
                    put(result, positions, intro, "截至2024年末，已完工及在开发土地整理项目按本期项目台账分别披露如下。", null, source);
                } else if (!completed && !construction && intro.text().contains("在开发土地面积")) {
                    var total = rows.get(rows.size() - 1);
                    put(result, positions, intro, "截至2024年末，公司在开发土地面积为" + total.get(1)
                        + "亩，计划总投资" + total.get(2) + "亿元，已投资" + total.get(3) + "亿元。", null, source);
                }
            }
            if (construction) {
                for (int j = table + 1; j < original.size(); j++) {
                    Block block = original.get(j);
                    if (block.table() || NEXT_SECTION.matcher(block.text()).matches()) break;
                    put(result, positions, block, j == table + 1
                        ? "表列期末余额为在建工程账面余额。计划总投资、累计已投和批复文号待项目台账及批复核实。"
                        + "东大街北地块配套工程的投资数据见表5-17。" : "", null, source);
                }
            } else if (completed) {
                for (int j = table + 1; j < Math.min(table + 4, original.size()); j++) {
                    Block block = original.get(j);
                    if (block.text().startsWith("注：未来三年") || block.text().startsWith("上述表格主要为")) {
                        put(result, positions, block, block.text().startsWith("注：")
                            ? "注：确认收入金额为台账列示的2023及2024年确认收入合计，回款计划按台账列示。" : "", null, source);
                    }
                }
            }
        }
        return result;
    }

    private void put(List<Block> result, Map<String, Integer> positions, Block original,
                     String text, List<List<String>> rows, String source) {
        Integer position = positions.get(original.id());
        if (position != null) result.set(position, new Block(original.id(), rows == null ? "text" : original.kind(), text, rows, false, "",
            List.of(source), text.isEmpty() && rows == null ? null : original.outlineLevel()));
    }

    private List<List<String>> landRows(Block table, boolean completed) {
        if (!(completed ? cell(sheet.get(1), 0).contains("已完工土地开发整理项目")
            : cell(sheet.get(60), 0).contains("在开发土地开发整理项目"))
            || table.rows().size() < 3 || table.rows().get(2).size() != 14) return List.of();
        List<List<String>> rows = new ArrayList<>(table.rows().subList(0, 2));
        List<String> years = new ArrayList<>(rows.get(1));
        for (int i = 0; i < years.size(); i++) {
            if (years.get(i).matches("202[234]")) years.set(i, Integer.toString(Integer.parseInt(years.get(i)) + 3));
        }
        rows.set(1, years);
        int start = completed ? 5 : 65;
        int end = completed ? 57 : 66;
        for (int i = start; i <= end; i++) {
            List<String> raw = sheet.get(i);
            String code = cell(raw, 0);
            if (raw == null || !(code.matches("\\d+") || code.equals("合计"))) continue;
            List<String> row = new ArrayList<>();
            for (int c = 0; c < 6; c++) row.add(cell(raw, c));
            if (row.get(2).matches("[345][0-9]{4}\\.0+")) {
                long serial = Long.parseLong(row.get(2).split("\\.")[0]);
                row.set(2, java.time.LocalDate.of(1899, 12, 30).plusDays(serial).toString());
            }
            if (completed) {
                var current = decimal(cell(raw, 9));
                var latest = decimal(cell(raw, 10));
                row.add(current == null && latest == null ? "—" : money(
                    (current == null ? BigDecimal.ZERO : current).add(latest == null ? BigDecimal.ZERO : latest)));
                for (int c = 11; c <= 17; c++) row.add(cell(raw, c));
            } else {
                for (int c : new int[] {6, 7, 8, 9, 11, 12, 13, 15}) row.add(cell(raw, c));
            }
            if (code.equals("合计")) row.subList(1, 3).clear();
            rows.add(row);
        }
        return rows.size() > 3 && rows.get(rows.size() - 1).get(0).equals("合计") ? rows : List.of();
    }

    private List<List<String>> constructionRows(Block table) {
        if (audit == null || table.rows().get(0).size() != 5) return List.of();
        String text = audit.text();
        int start = text.indexOf("重要在建工程项目");
        if (start < 0) return List.of();
        text = text.substring(start).split("无形资产", 2)[0];
        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of("序号", "项目名称", "计划总投资金额", "期末账面余额", "项目合规性文件"));
        var lines = AUDIT_ROW.matcher(text);
        while (lines.find()) {
            String name = lines.group(1).strip();
            var amounts = MONEY.matcher(lines.group());
            BigDecimal closing = null;
            while (amounts.find()) closing = decimal(amounts.group());
            if (closing == null) continue;
            if (name.replaceAll("\\s", "").equals("合计")) {
                rows.add(List.of("", "合计", "—", money(closing.movePointLeft(4)), "—"));
                break;
            }
            rows.add(List.of(Integer.toString(rows.size()), name, "待补充", money(closing.movePointLeft(4)), "待补充"));
        }
        return rows.size() >= 3 && rows.get(rows.size() - 1).get(1).equals("合计") ? rows : List.of();
    }

    private static String cell(List<String> row, int index) {
        return row == null || index >= row.size() ? "" : row.get(index).strip();
    }

    private static BigDecimal decimal(String value) {
        String number = value.replace(",", "");
        return number.matches("-?\\d+(?:\\.\\d+)?") ? new BigDecimal(number) : null;
    }

    private static String money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
