package org.ruoyi.service.prospectus;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.ruoyi.service.prospectus.ProspectusContent.*;

/** A single reusable snapshot for each revision of the project's source materials. */
final class ProspectusFinancialData {
    static final int VERSION = 11;
    private static final Pattern ISSUER = Pattern.compile("编制单位\\s*[：:]\\s*([^\\r\\n\\t]{2,90}?公司)");
    private static final Pattern SHEET = Pattern.compile("^工作表 (.+) 第 \\d+[–—-]\\d+ 行$");
    private static final Pattern AMOUNT = Pattern.compile("(?:-?\\d+(?:\\.\\d+)?|-?\\d{1,3}(?:,\\d{3})+(?:\\.\\d+)?)");
    private static final List<String> FINANCIAL = List.of("审计意见", "会计政策变更", "合并范围", "应收账款",
        "存货", "有息债务", "短期借款", "长期借款", "应付债券", "对外担保", "受限资产", "关联交易", "或有事项");
    private static final List<String> DEBT = List.of("债券代码", "证券代码", "债券简称", "直接债务融资工具",
        "公司债券", "中期票据", "短期融资券", "超短期融资券", "定向债务融资工具", "兑付", "偿还");

    record Snapshot(int schemaVersion, int sourceRevision, List<ProspectusMainStatements.Fact> facts,
                    List<Block> mainStatements, List<Block> financialDetails, List<DebtRow> debtRows,
                    Map<String, List<Source>> excerpts) { }
    record DebtRow(String date, String issuer, String code, String name, String currency,
                   String issueAmount, String balance, String redeemed, String unit, String source) { }

    private ProspectusFinancialData() { }

    static Snapshot extract(int revision, List<Source> sources) {
        var issuers = new LinkedHashSet<String>();
        for (Source source : sources) {
            if (source.location().contains("OCR") || !source.text().contains("合并资产负债表")) continue;
            var header = ISSUER.matcher(source.text());
            if (header.find()) issuers.add(header.group(1).replaceAll("\\s+", ""));
        }
        if (issuers.size() > 1) throw new org.ruoyi.common.core.exception.ServiceException(
            "底稿包含多个财务报表编制主体。请按发行人建立项目，或移除其他主体的报表后重试。");
        var finance = new ProspectusChapterSix(sources, "");
        return new Snapshot(VERSION, revision, finance.facts(), finance.standalone(ProspectusClientDraft.FINANCE),
            detailTables(sources), debtRows(sources),
            Map.of(ProspectusClientDraft.FINANCE, select(sources, FINANCIAL),
                ProspectusClientDraft.DEBT, select(sources, DEBT)));
    }

    static List<Block> detailTables(List<Source> sources) {
        List<String> fields = List.of("披露表", "期间", "口径", "项目", "币种", "金额单位", "金额");
        Map<String, List<String>> headers = new LinkedHashMap<>();
        Map<List<String>, String> values = new LinkedHashMap<>();
        Map<List<String>, String> positions = new LinkedHashMap<>();
        var conflicts = new LinkedHashSet<List<String>>();
        for (Source source : sources) {
            var sheet = SHEET.matcher(source.location());
            if (!sheet.matches()) continue;
            String sheetKey = source.reference().replaceFirst("-[0-9]+$", "") + "|" + sheet.group(1);
            for (String line : source.text().split("\\R")) {
                var cells = java.util.Arrays.stream(line.split("\\s*\\|\\s*", -1)).map(String::strip).toList();
                if (cells.containsAll(fields)) {
                    headers.put(sheetKey, cells);
                    continue;
                }
                List<String> header = headers.getOrDefault(sheetKey, List.of());
                var key = fields.subList(0, 6).stream().map(name -> column(header, cells, name)).toList();
                String value = amount(column(header, cells, "金额"));
                if (value.isEmpty() || key.stream().anyMatch(String::isBlank) || !key.get(1).matches("20\\d{2}.*")) continue;
                String previous = values.putIfAbsent(key, value);
                if (previous != null && !previous.equals(value)) conflicts.add(key);
                positions.putIfAbsent(key, source.fileName() + " · " + source.location() + " · 行 " + cells.get(0));
            }
        }
        var groups = new LinkedHashMap<String, List<List<String>>>();
        values.keySet().forEach(key -> groups.computeIfAbsent(key.get(0), ignored -> new ArrayList<>()).add(key));
        var result = new ArrayList<Block>();
        groups.forEach((name, keys) -> {
            var rows = new ArrayList<List<String>>();
            rows.add(fields.subList(1, fields.size()));
            for (var key : keys) {
                var row = new ArrayList<>(key.subList(1, key.size()));
                row.add(conflicts.contains(key) ? "待补充" : values.get(key));
                rows.add(row);
            }
            String id = ProspectusClientDraft.FINANCE + "-detail-" + result.size();
            result.add(new Block(id, "heading", name, null, false, "", List.of(), 2));
            boolean missing = keys.stream().anyMatch(conflicts::contains);
            result.add(new Block(id + "-table", "table", "", rows, missing,
                missing ? "来源冲突，请核对同期间同口径台账" : "", keys.stream().map(positions::get).distinct().toList()));
        });
        return result;
    }

    static List<DebtRow> debtRows(List<Source> sources) {
        Map<String, DebtRow> rows = new LinkedHashMap<>();
        var conflicts = new LinkedHashSet<String>();
        Map<String, List<String>> headers = new LinkedHashMap<>();
        for (Source source : sources) {
            var sheet = SHEET.matcher(source.location());
            if (!sheet.matches()) continue;
            String keyForHeader = source.reference().replaceFirst("-[0-9]+$", "") + "|" + sheet.group(1);
            List<String> header = headers.getOrDefault(keyForHeader, List.of());
            for (String line : source.text().split("\\R")) {
                List<String> cells = java.util.Arrays.stream(line.split("\\s*\\|\\s*", -1))
                    .map(String::strip).toList();
                if (cells.contains("证券代码") || cells.contains("债券代码")) {
                    header = cells;
                    headers.put(keyForHeader, cells);
                    continue;
                }
                String code = column(header, cells, "债券代码", "证券代码");
                String date = column(header, cells, "截至日期", "披露时点", "统计日期");
                String issuer = column(header, cells, "发行主体", "发行人");
                String name = column(header, cells, "债券简称", "证券简称", "债券名称");
                String currency = column(header, cells, "币种", "发行币种");
                String unit = column(header, cells, "金额单位", "单位");
                if (!code.matches("[A-Za-z0-9.-]{3,32}") || !date.matches("\\d{4}[-/.年]\\d{1,2}[-/.月]\\d{1,2}日?")
                    || issuer.isBlank() || name.isBlank() || currency.isBlank() || unit.isBlank()) continue;
                String value = amount(column(header, cells, "发行金额", "发行规模"));
                String balance = amount(column(header, cells, "存续余额", "当前余额"));
                String redeemed = amount(column(header, cells, "实际偿还金额", "实际偿还本金", "已兑付本金"));
                if (value.isBlank() && balance.isBlank() && redeemed.isBlank()) continue;
                String key = String.join("|", issuer, code, date, currency);
                String locator = source.fileName() + " · " + source.location() + " · 行 " + cells.get(0);
                var row = new DebtRow(date, issuer, code, name, currency, value, balance, redeemed, unit, locator);
                var existing = rows.putIfAbsent(key, row);
                if (existing != null && !existing.equals(new DebtRow(date, issuer, code, name, currency,
                    value, balance, redeemed, unit, existing.source()))) conflicts.add(key);
            }
        }
        conflicts.forEach(rows::remove);
        return List.copyOf(rows.values());
    }

    private static String amount(String value) {
        String normal = value.replace('，', ',');
        return AMOUNT.matcher(normal).matches() ? normal : "";
    }

    private static String column(List<String> header, List<String> cells, String... aliases) {
        for (String alias : aliases) {
            int i = header.indexOf(alias);
            if (i >= 0 && i < cells.size()) return cells.get(i);
        }
        return "";
    }

    static Block debtTable(List<DebtRow> data) {
        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of("披露时点", "发行主体", "债券代码", "债券名称", "币种", "金额单位", "发行金额", "存续余额", "实际偿还本金"));
        for (DebtRow row : data) {
            rows.add(List.of(row.date(), row.issuer(), row.code(), row.name(), row.currency(), row.unit(),
                row.issueAmount(), row.balance(), row.redeemed()));
        }
        return new Block(ProspectusClientDraft.DEBT + "-ledger", "table", "", rows, false, "",
            data.stream().map(DebtRow::source).distinct().toList());
    }

    private static List<Source> select(List<Source> sources, List<String> topics) {
        List<Source> result = new ArrayList<>();
        var locations = new LinkedHashSet<String>();
        for (String topic : topics) {
            int matches = 0;
            for (Source source : sources) {
                int match = source.text().indexOf(topic);
                if (match < 0 || !locations.add(source.reference())) continue;
                int from = Math.max(0, match - 280);
                int to = Math.min(source.text().length(), match + 1150);
                result.add(new Source(source.reference(), source.fileName(), source.location(),
                    source.text().substring(from, to)));
                if (++matches == 2) break;
            }
        }
        return List.copyOf(result);
    }
}
