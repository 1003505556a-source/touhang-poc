package org.ruoyi.service.prospectus;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import static org.ruoyi.service.prospectus.ProspectusContent.*;

final class ProspectusStatements {
    private static final Pattern CAPTION = Pattern.compile("^表6-([4-9])[：:]");
    private static final Pattern PAGE = Pattern.compile("^第\\s*(\\d+)\\s*页");
    private static final Pattern MATERIAL = Pattern.compile("^M\\d+-");
    private static final Pattern AMOUNT = Pattern.compile("-?(?:[1-9]\\d{0,2}(?:,\\d{3})+|0|[1-9]\\d*)\\.\\d{2}");

    record Cell(BigDecimal yuan, String reference) {
        String inWan() {
            return String.format(Locale.ROOT, "%,.2f", yuan.movePointLeft(4));
        }
    }

    private record Key(int table, int year, String label) { }
    private final Map<Key, Cell> values = new HashMap<>();
    private final Set<Key> conflicts = new HashSet<>();

    ProspectusStatements(Map<Integer, List<Source>> reports) {
        reports.forEach((year, entries) -> {
            var pages = new TreeMap<Integer, Source>();
            var material = MATERIAL.matcher(entries.get(0).reference());
            String latestMaterial = material.find() ? material.group() : "";
            for (Source source : entries) {
                if (!source.reference().startsWith(latestMaterial)) continue;
                var page = PAGE.matcher(source.location());
                if (page.find()) pages.putIfAbsent(Integer.parseInt(page.group(1)), source);
            }
            readScope(pages, year, "合并资产负债", 4);
            readScope(pages, year, "母公司资产负", 7);
        });
    }

    static int tableNumber(String caption) {
        var matcher = CAPTION.matcher(caption);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : 0;
    }

    static Set<String> tableBlocks(Chapter chapter) {
        if (!chapter.title().startsWith("第六章")) return Set.of();
        var ids = new HashSet<String>();
        int table = 0;
        for (Block block : chapter.blocks()) {
            if (block.text().startsWith("表6-")) table = tableNumber(block.text());
            if (block.table() && table != 0) {
                ids.add(block.id());
                table = 0;
            }
        }
        return ids;
    }

    Cell get(int table, int year, String label) {
        return values.get(new Key(table, year, label(label)));
    }

    private void readScope(NavigableMap<Integer, Source> pages, int year, String balanceTitle, int balanceTable) {
        for (var entry : pages.entrySet()) {
            int first = entry.getKey();
            String header = entry.getValue().text().lines().limit(16).reduce("", String::concat).replaceAll("\\s+", "");
            Source continuation = pages.get(first + 1);
            boolean period = header.contains(year + "年12月31")
                || header.contains((year % 100) + "年12月31") && has(continuation, balanceTitle, year + "年12月31");
            if (!header.contains(balanceTitle) || !period || !header.contains("人民币元")) continue;

            readPage(entry.getValue(), balanceTable, year);
            String otherScope = balanceTable == 4 ? "母公司" : "合并";
            boolean foundIncome = false;
            for (Source page : pages.subMap(first + 1, first + 7).values()) {
                if (headingContains(page, otherScope + "资产负")) break;
                if (!foundIncome && headingContains(page, balanceTitle) && has(page, "流动负债合计", "非流动负债")) {
                    readPage(page, balanceTable, year);
                }
                if (!foundIncome && headingContains(page, "利润表") && !headingContains(page, otherScope + "利润表")
                    && has(page, year + "年度", (year - 1) + "年度", "净利润")) {
                    readPage(page, balanceTable + 1, year);
                    foundIncome = true;
                } else if (foundIncome && !headingContains(page, otherScope + "现金流量表")
                    && has(page, year + "年度", (year - 1) + "年度", "经营活动", "筹资活动")) {
                    readPage(page, balanceTable + 2, year);
                    break;
                }
            }
            return;
        }
    }

    private boolean headingContains(Source page, String marker) {
        return page.text().lines().limit(8).reduce("", String::concat).replaceAll("\\s+", "").contains(marker);
    }

    private boolean has(Source source, String... markers) {
        if (source == null) return false;
        String text = source.text().replaceAll("\\s+", "");
        for (String marker : markers) {
            if (!text.contains(marker)) return false;
        }
        return true;
    }

    private void readPage(Source source, int table, int year) {
        for (String line : source.text().lines().toList()) {
            String[] parts = line.strip().split("\\s{2,}");
            if (parts.length < 3) continue;
            String label = label(parts[0]);
            if (label.isEmpty()) continue;

            // Require two identifiable amount columns. A lone number has no reliable period.
            String latest = amountToken(parts[parts.length - 2]);
            String prior = amountToken(parts[parts.length - 1]);
            if (!latest.matches("[-,]?[0-9].*") || !prior.matches("[-,]?[0-9].*")) continue;
            String location = source.fileName() + " · " + source.location() + " · " + parts[0].strip();
            put(new Key(table, year, label), latest, location);
            put(new Key(table, year - 1, label), prior, location + "（比较列）");
        }
    }

    private void put(Key key, String token, String reference) {
        if (!AMOUNT.matcher(token).matches() || conflicts.contains(key)) return;
        var cell = new Cell(new BigDecimal(token.replace(",", "")), reference + " · " + key.year());
        Cell before = values.putIfAbsent(key, cell);
        if (before != null && before.yuan().compareTo(cell.yuan()) != 0) {
            values.remove(key);
            conflicts.add(key);
        }
    }

    private static String amountToken(String amount) {
        return amount.replace('−', '-').replace('，', ',').replaceAll("\\s+", "")
            .replaceAll("[|}\\]]+$", "");
    }

    static String label(String name) {
        String label = name.replaceAll("\\s+", "")
            .replaceFirst("^(?:[一二三四五六七八九十]+[、.]|[（(]?[0-9]+[）).、．])", "")
            .replaceFirst("^(?:其中|加|减)[：:，,;；]", "").replaceFirst("[（(《〈〔“].*$", "")
            .replaceAll("[：:，,。]+$", "").replace("其它", "其他").replace("以及", "及");
        return switch (label) {
            case "资产合计" -> "资产总计";
            case "资本公积金" -> "资本公积";
            case "营业总收入" -> "营业收入";
            case "一年内到期的非流动负债", "年内到期的非流动负债" -> "一年内到期的非流动负债";
            case "公允价值变动净收益" -> "公允价值变动收益";
            case "归属于母公司股东的净利润" -> "归属于母公司所有者的净利润";
            default -> label;
        };
    }
}
