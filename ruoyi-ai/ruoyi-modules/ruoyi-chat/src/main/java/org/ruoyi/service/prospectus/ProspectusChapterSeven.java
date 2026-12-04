package org.ruoyi.service.prospectus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.ruoyi.service.prospectus.ProspectusContent.*;

final class ProspectusChapterSeven {
    private static final String NOTE = "债券清单原文核对";
    private static final Pattern FILE = Pattern.compile("^相同发行人\\s*(\\d{4}-\\d{2}-\\d{2})\\.xlsx$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHEET = Pattern.compile("^工作表\\s+相同发行人\\s+第\\s+\\d+[–—-]\\d+\\s*行$");
    private static final List<String> FIELDS = List.of("证券代码", "证券简称", "起息日期", "到期日期",
        "发行期限", "当前余额(亿元)", "票面利率(发行时)%");
    private static final List<String> COLUMNS = List.of("证券代码", "证券简称", "起息日期", "到期日期",
        "发行期限（年）", "清单余额（亿元）", "发行时票面利率（%）");

    record Bond(String code, String name, String start, String maturity, String tenor, BigDecimal balance, String coupon) {
        List<String> cells() {
            return List.of(code, name, start, maturity, tenor, balance.toPlainString(), coupon);
        }
    }

    record Snapshot(LocalDate date, List<Bond> bonds, List<String> refs) {
        String summary() {
            BigDecimal total = bonds.stream().map(Bond::balance).reduce(BigDecimal.ZERO, BigDecimal::add);
            return "上传的同一发行人清单文件名标注日期为" + date + "。该清单列示境内正余额债券"
                + bonds.size() + "只，余额合计" + total.stripTrailingZeros().toPlainString() + "亿元，详见下表。";
        }
    }

    static Snapshot read(List<Source> evidence) {
        var files = new LinkedHashMap<String, List<Source>>();
        for (Source source : evidence) {
            if (!FILE.matcher(source.fileName()).matches() || !SHEET.matcher(source.location()).matches()) continue;
            String material = source.reference().replaceFirst("-[0-9]+$", "");
            files.computeIfAbsent(material, ignored -> new ArrayList<>()).add(source);
        }
        Snapshot latest = null;
        boolean conflict = false;
        for (var pages : files.values()) {
            var snapshot = readFile(pages);
            if (snapshot == null) continue;
            if (latest == null || snapshot.date().isAfter(latest.date())) {
                latest = snapshot;
                conflict = false;
            } else if (latest.date().equals(snapshot.date()) && !latest.bonds().equals(snapshot.bonds())) {
                conflict = true;
            }
        }
        return conflict ? null : latest;
    }

    private static Snapshot readFile(List<Source> pages) {
        var file = FILE.matcher(pages.get(0).fileName());
        if (!file.matches()) return null;
        LocalDate date = date(file.group(1));
        if (date == null) return null;
        List<String> header = List.of();
        Map<String, Bond> bonds = new LinkedHashMap<>();
        List<String> refs = new ArrayList<>();
        for (Source page : pages) {
            boolean used = false;
            for (String line : page.text().lines().toList()) {
                List<String> cells = Arrays.stream(line.split("\\s*\\|\\s*", -1)).map(String::strip).toList();
                if (cells.containsAll(FIELDS)) {
                    header = cells;
                    continue;
                }
                if (header.isEmpty() || cells.size() < 2 || !cells.get(1).matches("\\d+")) continue;
                List<String> row = new ArrayList<>();
                for (String field : FIELDS) {
                    int index = header.indexOf(field);
                    if (index >= cells.size()) return null;
                    row.add(cells.get(index));
                }
                if (!row.get(5).matches("\\d+(?:\\.\\d+)?")) return null;
                var balance = new BigDecimal(row.get(5)).stripTrailingZeros();
                if (balance.signum() == 0 || !row.get(0).matches("\\d{6,12}\\.(?:IB|SH|SZ|BJ)")) continue;
                var start = date(row.get(2));
                var end = date(row.get(3));
                if (row.get(1).isBlank() || start == null || end == null || start.isAfter(date) || end.isBefore(date)
                    || !row.get(4).matches("\\d+(?:\\.\\d+)?") || !row.get(6).matches("\\d+(?:\\.\\d+)?")) return null;
                String tenor = new BigDecimal(row.get(4)).stripTrailingZeros().toPlainString();
                String coupon = new BigDecimal(row.get(6)).stripTrailingZeros().toPlainString();
                Bond bond = new Bond(row.get(0), row.get(1), row.get(2), row.get(3), tenor, balance, coupon);
                var prior = bonds.putIfAbsent(bond.code(), bond);
                if (prior != null && !prior.equals(bond)) return null;
                used = true;
            }
            if (used) refs.add(page.fileName() + " · " + page.location());
        }
        return bonds.isEmpty() ? null : new Snapshot(date, List.copyOf(bonds.values()), List.copyOf(refs));
    }

    static Chapter fill(Chapter chapter, Snapshot snapshot, int revision) {
        List<Block> blocks = new ArrayList<>();
        List<String> omitted = new ArrayList<>(chapter.omittedBlockIds());
        String caption = "";
        boolean summary = false;
        boolean table = false;
        for (Block block : chapter.blocks()) {
            if (block.table()) {
                if (caption.contains("境外")) {
                    blocks.add(update(block, "", List.of(block.rows().get(0)), true,
                        "需补同一时点境外债券及合并范围内子公司债券资料。", List.of()));
                } else if (!table && block.rows().get(0).size() == COLUMNS.size()) {
                    List<List<String>> rows = new ArrayList<>();
                    rows.add(COLUMNS);
                    snapshot.bonds().forEach(bond -> rows.add(bond.cells()));
                    blocks.add(update(block, "", rows, true,
                        "覆盖上传清单中的同一发行人境内证券。合并范围其他主体、境外债及实际兑付情况需补证。", snapshot.refs()));
                    table = true;
                } else {
                    omitted.add(block.id());
                }
                caption = "";
            } else if (block.text().matches("^表\\s*[七7].*")) {
                caption = block.text();
                blocks.add(block);
            } else if (block.heading()) {
                blocks.add(block);
            } else if (!summary) {
                blocks.add(update(block, snapshot.summary(), null, false, "", snapshot.refs()));
                summary = true;
            } else {
                omitted.add(block.id());
            }
        }
        return summary && table ? new Chapter(chapter.id(), chapter.title(), List.copyOf(blocks), false, revision, List.copyOf(omitted)) : null;
    }

    static boolean structured(Block block) {
        return block.note() != null && block.note().startsWith(NOTE);
    }

    static Chapter withSupplement(Chapter draft, Chapter layout, Block supplement) {
        var slot = layout.blocks().stream().filter(block -> !block.heading() && !block.table()
            && draft.omittedBlockIds().contains(block.id())).findFirst().orElse(null);
        if (slot == null) return draft;
        var blocks = new ArrayList<>(draft.blocks());
        blocks.add(update(slot, supplement.text(), null, false, "", supplement.sources()));
        return new Chapter(draft.id(), draft.title(), List.copyOf(blocks), false, draft.sourceRevision(),
            draft.omittedBlockIds().stream().filter(id -> !id.equals(slot.id())).toList());
    }

    private static Block update(Block block, String text, List<List<String>> rows, boolean missing, String note, List<String> refs) {
        return new Block(block.id(), block.kind(), text, rows, missing, NOTE + "：" + note, refs, block.outlineLevel());
    }

    private static LocalDate date(String value) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException error) {
            return null;
        }
    }
}
