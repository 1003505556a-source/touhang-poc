package org.ruoyi.service.prospectus;

import com.fasterxml.jackson.databind.JsonNode;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPPrGeneral;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STStyleType;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.json.utils.JsonUtils;
import org.ruoyi.config.FinancialReportAgentProperties;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import static org.ruoyi.service.prospectus.ProspectusContent.*;

@Component
public class ProspectusDocuments {
    private static final Pattern CHAPTER = Pattern.compile("^第\\s*[一二三四五六七八九十百0-9]+\\s*章[\\s　：:]*\\S.{0,80}$");
    private static final Pattern SUBHEADING = Pattern.compile("^(?:[一二三四五六七八九十]+[、.]|[（(][一二三四五六七八九十]+[）)])[^。！？%]{2,52}$");
    private static final int WORD_BLOCK = 2200;
    private final String endpoint;
    private final String healthEndpoint;
    private final OkHttpClient client;

    public ProspectusDocuments(FinancialReportAgentProperties properties) {
        String baseUrl = properties.getBaseUrl().replaceFirst("/+$", "");
        endpoint = baseUrl + "/api/prospectus/parse";
        healthEndpoint = baseUrl + "/api/health";
        client = new OkHttpClient.Builder()
            .connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
            .readTimeout(Duration.ofMinutes(12))
            .writeTimeout(Duration.ofMinutes(2))
            .callTimeout(Duration.ofMinutes(14))
            .build();
    }

    public List<String> gatewayModels() {
        Request request = new Request.Builder().url(healthEndpoint).get().build();
        var call = client.newCall(request);
        call.timeout().timeout(4, java.util.concurrent.TimeUnit.SECONDS);
        try (Response response = call.execute()) {
            if (!response.isSuccessful() || response.body() == null) return List.of();
            JsonNode values = JsonUtils.getObjectMapper().readTree(response.body().byteStream()).path("available_models");
            List<String> result = new ArrayList<>();
            values.forEach(value -> result.add(value.asText().toLowerCase(Locale.ROOT)));
            return result;
        } catch (IOException error) {
            return List.of();
        }
    }

    public List<Chapter> outline(byte[] bytes) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            List<Chapter> chapters = new ArrayList<>();
            List<Block> blocks = new ArrayList<>();
            String title = "封面与前置披露";
            StringBuilder text = new StringBuilder();
            boolean toc = false;
            for (var element : doc.getBodyElements()) {
                if (element instanceof XWPFParagraph p) {
                    String line = p.getText().strip();
                    String style = p.getStyle();
                    if (line.isBlank()) continue;
                    if (line.replaceAll("\\s", "").equals("目录")) {
                        flush(blocks, text);
                        toc = true;
                        continue;
                    }
                    if ((style != null && style.toUpperCase(Locale.ROOT).startsWith("TOC"))
                        || line.contains("\t") && line.matches("(?s).*\\t\\s*\\d+\\s*$")) continue;
                    if (CHAPTER.matcher(line).matches()) {
                        flush(blocks, text);
                        addChapter(chapters, title, blocks);
                        title = line;
                        blocks = new ArrayList<>();
                        toc = false;
                    } else if (!toc) {
                        if (SUBHEADING.matcher(line).matches()) {
                            flush(blocks, text);
                            blocks.add(block("heading", line, null));
                        } else {
                            if (!text.isEmpty() && text.length() + line.length() > WORD_BLOCK) flush(blocks, text);
                            text.append(text.isEmpty() ? "" : "\n").append(line);
                        }
                    }
                } else if (element instanceof XWPFTable table && !toc) {
                    flush(blocks, text);
                    List<List<String>> rows = table.getRows().stream()
                        .map(row -> row.getTableCells().stream().map(cell -> cell.getText().strip()).toList())
                        .filter(row -> !row.isEmpty()).toList();
                    if (!rows.isEmpty()) blocks.add(block("table", "", rows));
                }
            }
            flush(blocks, text);
            addChapter(chapters, title, blocks);
            if (chapters.isEmpty()) throw new ServiceException("上期募集说明书未提取到可编排的正文");
            if (chapters.size() == 1 && chapters.get(0).title().equals("封面与前置披露")) {
                throw new ServiceException("上期模板须包含以“第…章”开头的章节标题");
            }
            return chapters;
        }
    }

    private static final String SCOPED_PREFIX = "skill-";
    private static final Pattern ITEM_HEADING = Pattern.compile("^\\d+[、.．][^。！？]{1,90}$");

    static boolean scopedId(String id) {
        return id.startsWith(SCOPED_PREFIX);
    }

    private static final String FULL_PREFIX = "skill-full-";
    private static final String RENEWAL_PREFIX = "skill-renewal-";
    private static final String BACKFILL_PREFIX = "skill-backfill-";

    public List<Chapter> scopedChapters(byte[] template, String skillId) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(template))) {
            List<IBodyElement> body = doc.getBodyElements();
            if ("full".equals(skillId)) return fullChapters(body);
            if ("renewal".equals(skillId)) {
                return fullChapters(body).stream().map(chapter -> new Chapter(
                    RENEWAL_PREFIX + chapter.id().substring(FULL_PREFIX.length()), chapter.title(),
                    chapter.blocks(), chapter.reviewed(), chapter.sourceRevision())).toList();
            }
            if ("backfill".equals(skillId) || ProspectusImportedSkills.LATEST.equals(skillId)) {
                List<Chapter> focus = ProspectusScope.focus(fullChapters(body));
                if ("backfill".equals(skillId) && focus.size() != ProspectusScope.NUMBERS.size()) {
                    throw new ServiceException("模板未找到第二、五、六、七章的四处重点字段回填范围");
                }
                return focus.stream().map(chapter -> new Chapter(
                    BACKFILL_PREFIX + chapter.id().substring(FULL_PREFIX.length()), chapter.title(),
                    chapter.blocks(), chapter.reviewed(), chapter.sourceRevision())).toList();
            }
            return List.of(scopedChapter(body, skillId));
        }
    }

    private List<Chapter> fullChapters(List<IBodyElement> body) {
        List<Chapter> chapters = new ArrayList<>();
        List<Block> blocks = new ArrayList<>();
        String title = "封面";
        boolean contents = false;
        for (int i = 0; i < body.size(); i++) {
            String id = FULL_PREFIX + chapters.size();
            if (body.get(i) instanceof XWPFParagraph paragraph) {
                String line = paragraph.getText().strip();
                if (line.isBlank()) continue;
                String style = paragraph.getStyle();
                if (style != null && style.toUpperCase(Locale.ROOT).startsWith("TOC")) continue;
                if (line.replaceAll("\\s", "").equals("目录")) {
                    contents = true;
                    continue;
                }
                boolean chapterStart = CHAPTER.matcher(line).matches() || line.equals("重要提示")
                    || line.equals("声明与承诺") || line.matches("^附[录件][一二三四五六七八九十0-9]*[\\s：:].*");
                if (chapterStart && !line.contains("\t")) {
                    if (!blocks.isEmpty()) chapters.add(new Chapter(id, title, List.copyOf(blocks), false, null));
                    blocks.clear();
                    title = line;
                    contents = false;
                } else if (!contents) {
                    var properties = paragraph.getCTP().getPPr();
                    Integer level = properties == null || !properties.isSetOutlineLvl() ? null
                        : properties.getOutlineLvl().getVal().intValue();
                    boolean inOutline = level != null && level < 9;
                    boolean heading = inOutline || SUBHEADING.matcher(line).matches() || ITEM_HEADING.matcher(line).matches();
                    blocks.add(new Block(id + "-" + i, heading ? "heading" : "text", line, null, false, "", List.of(),
                        inOutline ? level : null));
                }
            } else if (!contents && body.get(i) instanceof XWPFTable table) {
                List<List<String>> rows = tableRows(table);
                if (!rows.isEmpty()) blocks.add(new Block(id + "-" + i, "table", "", rows, false, "", List.of()));
            }
        }
        if (!blocks.isEmpty()) chapters.add(new Chapter(FULL_PREFIX + chapters.size(), title, List.copyOf(blocks), false, null));
        if (chapters.isEmpty()) throw new ServiceException("原模板没有可处理的全文内容");
        return List.copyOf(chapters);
    }

    public Chapter scopedChapter(byte[] template, String skillId) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(template))) {
            return scopedChapter(doc.getBodyElements(), skillId);
        }
    }

    private Chapter scopedChapter(List<IBodyElement> body, String skillId) {
        String id = SCOPED_PREFIX + skillId;
        String title = null;
        List<Block> blocks = new ArrayList<>();
        boolean notice = "notice".equals(skillId);
        String number = switch (skillId) {
            case "chapter-5" -> "[五5]";
            case "chapter-6" -> "[六6]";
            case "chapter-7" -> "[七7]";
            default -> "[二2]";
        };
        for (int i = 0; i < body.size(); i++) {
            if (!(body.get(i) instanceof XWPFParagraph paragraph)) {
                if (title != null && body.get(i) instanceof XWPFTable table) {
                    blocks.add(new Block(id + "-" + i, "table", "", tableRows(table), false, "", List.of()));
                }
                continue;
            }
            String line = paragraph.getText().strip();
            boolean top = CHAPTER.matcher(line).matches();
            if (title == null) {
                if (notice ? line.equals("重要提示") : line.matches("^第\\s*" + number + "\\s*章.*")) title = line;
            } else if (top) {
                break;
            } else if (!line.isBlank() && (paragraph.getStyle() == null || !paragraph.getStyle().toUpperCase(Locale.ROOT).startsWith("TOC"))) {
                boolean heading = SUBHEADING.matcher(line).matches() || ITEM_HEADING.matcher(line).matches();
                blocks.add(new Block(id + "-" + i, heading ? "heading" : "text", line, null, false, "", List.of()));
            }
        }
        if (title == null || blocks.isEmpty()) throw new ServiceException("模板未找到所选 Skill 的完整正文");
        return new Chapter(id, title, List.copyOf(blocks), false, null);
    }

    private List<List<String>> tableRows(XWPFTable table) {
        return table.getRows().stream().map(row -> row.getTableCells().stream()
            .map(cell -> cell.getText().strip()).toList()).filter(row -> !row.isEmpty()).toList();
    }

    public byte[] exportTemplate(byte[] template, List<Chapter> outline, List<Chapter> draft) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(template));
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            List<IBodyElement> body = doc.getBodyElements();
            var projectTables = new java.util.HashSet<Integer>();
            var currentDetailTables = new java.util.HashSet<Integer>();
            Map<Integer, String> tableNotices = new HashMap<>();
            Map<Integer, String> paragraphs = new HashMap<>();
            Map<Integer, List<List<String>>> tables = new HashMap<>();
            Map<Integer, String> statementReviewNotes = new java.util.TreeMap<>(java.util.Comparator.reverseOrder());
            var omitted = new java.util.TreeSet<Integer>(java.util.Comparator.reverseOrder());
            var expanded = new java.util.HashSet<Integer>();
            Map<String, Chapter> originals = new HashMap<>();
            outline.forEach(chapter -> originals.put(chapter.id(), chapter));
            for (Chapter chapter : draft) {
                if (!scopedId(chapter.id())) {
                    collectExisting(body, originals.get(chapter.id()), chapter, paragraphs, tables);
                }
            }
            Map<String, Chapter> full = new HashMap<>();
            if (draft.stream().anyMatch(chapter -> chapter.id().startsWith(FULL_PREFIX) || chapter.id().startsWith(BACKFILL_PREFIX)
                || chapter.id().startsWith(RENEWAL_PREFIX))) {
                fullChapters(body).forEach(chapter -> full.put(chapter.id(), chapter));
            }
            for (Chapter chapter : draft) {
                if (!scopedId(chapter.id())) continue;
                String id = chapter.id();
                Chapter original = id.startsWith(BACKFILL_PREFIX) ? full.get(FULL_PREFIX + id.substring(BACKFILL_PREFIX.length()))
                    : id.startsWith(RENEWAL_PREFIX) ? full.get(FULL_PREFIX + id.substring(RENEWAL_PREFIX.length()))
                    : id.startsWith(FULL_PREFIX) ? full.get(id) : scopedChapter(body, id.substring(SCOPED_PREFIX.length()));
                if (original == null) throw new ServiceException("稿件章节无法定位到原模板");
                Map<String, Block> before = new HashMap<>();
                original.blocks().forEach(block -> before.put(block.id(), block));
                if (List.of("六", "七").contains(ProspectusScope.number(chapter))) {
                    for (String blockId : chapter.omittedBlockIds()) {
                        if (!before.containsKey(blockId)) throw new ServiceException("跳过的块无法定位到原模板");
                        omitted.add(Integer.parseInt(blockId.substring(blockId.lastIndexOf('-') + 1)));
                    }
                }
                for (Block block : chapter.blocks()) {
                    Block old = before.get(block.id());
                    if (old == null) throw new ServiceException("稿件与原模板定位不一致");
                    int position = Integer.parseInt(block.id().substring(block.id().lastIndexOf('-') + 1));
                    if (block.table() && !block.rows().equals(old.rows())) {
                        tables.put(position, block.rows());
                        if (id.startsWith(RENEWAL_PREFIX) && isResizableDisclosureTable(body, position)) projectTables.add(position);
                        if ("六".equals(ProspectusScope.number(chapter)) && ProspectusChapterSix.scopeResult(block)) projectTables.add(position);
                        if ("六".equals(ProspectusScope.number(chapter)) && ProspectusChapterSix.detailResult(block)) currentDetailTables.add(position);
                        if ("七".equals(ProspectusScope.number(chapter)) && ProspectusChapterSeven.structured(block)) currentDetailTables.add(position);
                        if ("六".equals(ProspectusScope.number(chapter)) && !old.rows().isEmpty() && !block.rows().isEmpty()
                            && old.rows().get(0).size() == 3 && block.rows().get(0).size() == 4) expanded.add(position);
                    }
                    boolean disclosureNotice = block.note() != null && (block.note().startsWith(ProspectusAudit.MARK)
                        || block.note().startsWith(ProspectusAudit.HISTORICAL));
                    if (block.table() && disclosureNotice) tableNotices.put(position, block.note());
                    if (block.table() && block.missing() && block.note() != null
                        && (ProspectusChapterSix.structured(block) || ProspectusChapterSeven.structured(block))) {
                        statementReviewNotes.put(position, block.note());
                    }
                    if (!block.table() && (!block.heading() || disclosureNotice || ProspectusChapterSix.detailResult(block))
                        && (!block.text().equals(old.text()) || block.missing())) {
                        paragraphs.put(position, exportText(block.text(), block));
                    }
                }
            }
            paragraphs.forEach((position, text) -> replaceDisclosureText((XWPFParagraph) body.get(position), text));
            tables.forEach((position, rows) -> {
                var table = (XWPFTable) body.get(position);
                if (expanded.contains(position)) addStatementColumn(table);
                if (currentDetailTables.contains(position)) {
                    if (table.getRows().size() > 1 && table.getRow(0).getTableCells().size() == 1
                        && rows.get(0).size() > 1) table.removeRow(0);
                    for (int i = table.getRows().size() - 1; i >= rows.size(); i--) table.removeRow(i);
                }
                replaceRows(table, rows, projectTables.contains(position) || currentDetailTables.contains(position));
            });
            tableNotices.forEach((position, note) -> {
                var table = (XWPFTable) body.get(position);
                var run = table.getRow(0).getCell(0).getParagraphs().get(0).createRun();
                run.addBreak();
                run.setColor("C00000");
                run.setText(note);
            });
            if (draft.stream().anyMatch(chapter -> chapter.id().startsWith(RENEWAL_PREFIX))) {
                doc.getHeaderList().forEach(header -> header.getParagraphs().forEach(paragraph -> {
                    String text = paragraph.getText();
                    if (text.contains("2022年度第二期债务融资工具")) {
                        replaceText(paragraph, text.replace("2022年度第二期债务融资工具", "2025年度债务融资工具"));
                    }
                }));
            }
            if (!full.isEmpty()) doc.enforceUpdateFields();
            var changedPositions = new java.util.TreeSet<Integer>(java.util.Comparator.reverseOrder());
            changedPositions.addAll(omitted);
            changedPositions.addAll(statementReviewNotes.keySet());
            for (int position : changedPositions) {
                if (omitted.contains(position)) {
                    doc.removeBodyElement(position);
                } else {
                    var table = (XWPFTable) body.get(position);
                    try (var cursor = table.getCTTbl().newCursor()) {
                        var notice = doc.insertNewParagraph(cursor);
                        notice.getCTP().addNewPPr();
                        notice.setKeepNext(true);
                        var run = notice.createRun();
                        run.setColor("9C3B12");
                        run.setFontSize(9);
                        run.setText("工作稿取数提示：" + statementReviewNotes.get(position));
                    }
                }
            }
            doc.write(output);
            return output.toByteArray();
        }
    }

    private void addStatementColumn(XWPFTable table) {
        var grid = table.getCTTbl().getTblGrid();
        int[] widths = null;
        if (grid != null && grid.sizeOfGridColArray() == 3) {
            var original = grid.getGridColList().stream()
                .map(col -> col.isSetW() ? col.getW().toString() : "")
                .filter(width -> width.matches("[1-9]\\d{0,5}"))
                .mapToInt(Integer::parseInt).toArray();
            grid.addNewGridCol().set(grid.getGridColArray(2));
            if (original.length == 3) {
                int total = original[0] + original[1] + original[2];
                int label = Math.min(original[0], total * 36 / 100);
                int amount = (total - label) / 3;
                widths = new int[]{label, amount, amount, total - label - 2 * amount};
                for (int c = 0; c < widths.length; c++) grid.getGridColArray(c).setW(java.math.BigInteger.valueOf(widths[c]));
            }
        }
        for (var row : table.getRows()) {
            if (row.getTableCells().size() != 3) throw new ServiceException("主表含合并列，无法自动加入最近一期");
            var previous = row.getCell(2);
            var extra = row.addNewTableCell();
            if (previous.getCTTc().isSetTcPr()) {
                extra.getCTTc().setTcPr(previous.getCTTc().getTcPr());
            }
            if (widths != null) {
                for (int c = 0; c < widths.length; c++) row.getCell(c).setWidth(Integer.toString(widths[c]));
            }
            var source = previous.getParagraphs().get(0);
            var target = extra.getParagraphs().get(0);
            if (source.getCTP().isSetPPr()) target.getCTP().setPPr(source.getCTP().getPPr());
            if (!source.getRuns().isEmpty() && source.getRuns().get(0).getCTR().isSetRPr()) {
                target.createRun().getCTR().setRPr(source.getRuns().get(0).getCTR().getRPr());
            }
        }
    }

    private void collectExisting(List<IBodyElement> body, Chapter original, Chapter draft,
                                 Map<Integer, String> paragraphs, Map<Integer, List<List<String>>> tables) {
        if (original == null) throw new ServiceException("原稿章节无法定位到模板");
        int cursor = findParagraph(body, 0, original.title()) + 1;
        Map<String, Block> changes = new HashMap<>();
        draft.blocks().forEach(block -> changes.put(block.id(), block));
        for (Block block : original.blocks()) {
            Block change = changes.get(block.id());
            if (block.table()) {
                while (cursor < body.size() && (!(body.get(cursor) instanceof XWPFTable table)
                    || !tableRows(table).equals(block.rows()))) cursor++;
                if (cursor == body.size()) throw new ServiceException("原稿表格无法定位到模板");
                if (change != null && !change.rows().equals(block.rows())) tables.put(cursor, change.rows());
                cursor++;
                continue;
            }
            String[] lines = block.text().split("\\n", -1);
            String[] revised = change == null || block.heading() ? lines : change.text().split("\\n", -1);
            if (lines.length != revised.length) {
                throw new ServiceException("原稿有人工修改的段落数量与模板不同，无法无损合并导出");
            }
            for (int i = 0; i < lines.length; i++) {
                int position = findParagraph(body, cursor, lines[i]);
                if (!lines[i].equals(revised[i]) || change != null && change.missing() && i == 0) {
                    paragraphs.put(position, i == 0 ? exportText(revised[i], change) : revised[i]);
                }
                cursor = position + 1;
            }
        }
    }

    private int findParagraph(List<IBodyElement> body, int from, String text) {
        for (int i = from; i < body.size(); i++) {
            if (body.get(i) instanceof XWPFParagraph p && p.getText().strip().equals(text)) return i;
        }
        throw new ServiceException("原稿段落无法定位到模板");
    }

    private void replaceDisclosureText(XWPFParagraph paragraph, String text) {
        int notice = text.indexOf(ProspectusAudit.MARK);
        if (notice < 0) notice = text.indexOf(ProspectusAudit.HISTORICAL);
        if (notice < 0) {
            replaceText(paragraph, text);
            return;
        }
        replaceText(paragraph, text.substring(0, notice));
        var run = paragraph.createRun();
        run.setColor("C00000");
        run.setText(text.substring(notice));
    }

    private String exportText(String text, Block block) {
        if (block != null && block.note() != null && block.note().startsWith(ProspectusAudit.MARK)) {
            return text + " " + block.note();
        }
        return block != null && block.missing() && !text.contains("待补充")
            ? text + "【待核实】" + (block.note() == null ? "" : block.note()) : text;
    }

    private void replaceText(XWPFParagraph paragraph, String text) {
        if (paragraph.getText().strip().equals(text)) return;
        var runs = paragraph.getRuns();
        if (runs.isEmpty()) {
            paragraph.createRun().setText(text);
            return;
        }
        boolean written = false;
        for (var run : runs) {
            var node = run.getCTR();
            for (int i = 0; i < node.sizeOfTArray(); i++) {
                run.setText(written ? "" : text, i);
                written = true;
            }
        }
        if (!written) runs.get(0).setText(text);
    }

    private boolean isResizableDisclosureTable(List<IBodyElement> body, int position) {
        for (int i = position - 1; i >= 0 && body.get(i) instanceof XWPFParagraph paragraph; i--) {
            String text = paragraph.getText().strip();
            if (text.isBlank() || text.startsWith("单位")) continue;
            return ProspectusProjects.projectCaption(text) || text.startsWith("表6-3：");
        }
        return false;
    }

    private void replaceRows(XWPFTable table, List<List<String>> rows, boolean projectTable) {
        int originalSize = table.getRows().size();
        if (originalSize == 0 || rows.isEmpty()) throw new ServiceException("项目表缺少表格行");
        if (originalSize != rows.size() && !projectTable) throw new ServiceException("稿件表格行数与原模板不符");
        if (rows.size() == 1) {
            replaceRow(table.getRow(0), rows.get(0));
            for (int r = originalSize - 1; r > 0; r--) table.removeRow(r);
            return;
        }
        int last = originalSize - 1;
        int kept = Math.min(last, rows.size() - 1);
        for (int r = 0; r < kept; r++) replaceRow(table.getRow(r), rows.get(r));
        replaceRow(table.getRow(last), rows.get(rows.size() - 1));
        if (originalSize >= rows.size()) {
            for (int r = last - 1; r >= kept; r--) table.removeRow(r);
            return;
        }
        for (int r = last; r < rows.size() - 1; r++) {
            var template = table.getRow(last - 1);
            var copy = (org.openxmlformats.schemas.wordprocessingml.x2006.main.CTRow) template.getCtRow().copy();
            var row = new XWPFTableRow(copy, table);
            replaceRow(row, rows.get(r));
            if (!table.addRow(row, r)) throw new ServiceException("项目表明细行无法写入");
        }
    }

    private void replaceRow(XWPFTableRow row, List<String> values) {
        var cells = row.getTableCells();
        if (cells.size() != values.size()) throw new ServiceException("稿件表格列数与原模板不符");
        for (int c = 0; c < cells.size(); c++) {
            var cell = cells.get(c);
            String value = values.get(c);
            if (cell.getText().strip().equals(value)) continue;
            List<XWPFParagraph> cellParagraphs = cell.getParagraphs();
            if (cellParagraphs.isEmpty()) throw new ServiceException("稿件表格单元格无法原位回填");
            String[] lines = value.split("\\R", cellParagraphs.size());
            for (int i = 0; i < cellParagraphs.size(); i++) {
                replaceText(cellParagraphs.get(i), i < lines.length ? lines[i] : "");
            }
        }
    }

    private void flush(List<Block> blocks, StringBuilder text) {
        if (!text.isEmpty()) {
            blocks.add(block("text", text.toString(), null));
            text.setLength(0);
        }
    }

    private Block block(String kind, String text, List<List<String>> rows) {
        return new Block("", kind, text, rows, false, "", List.of());
    }

    private void addChapter(List<Chapter> chapters, String title, List<Block> blocks) {
        if (blocks.isEmpty() && chapters.isEmpty() && title.equals("封面与前置披露")) return;
        String id = "c" + chapters.size();
        List<Block> indexed = new ArrayList<>();
        for (int i = 0; i < blocks.size(); i++) {
            Block b = blocks.get(i);
            indexed.add(new Block(id + "-" + i, b.kind(), b.text(), b.rows(), false, "", List.of()));
        }
        chapters.add(new Chapter(id, title, indexed, false, null));
    }

    public List<Passage> parse(String suffix, byte[] bytes) throws IOException {
        if (suffix.equals(".xlsx") || suffix.equals(".xls")) return workbook(bytes);
        if (suffix.equals(".txt") || suffix.equals(".csv")) {
            return plainText(bytes);
        }
        Request request = new Request.Builder().url(endpoint).header("X-Document-Suffix", suffix)
            .post(RequestBody.create(bytes, okhttp3.MediaType.get("application/octet-stream"))).build();
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                throw new ServiceException("文档解析引擎未能读取材料，请检查文件是否完整");
            }
            JsonNode node = JsonUtils.getObjectMapper().readTree(response.body().byteStream());
            List<Passage> passages = new ArrayList<>();
            for (JsonNode page : node.path("pages")) {
                String value = page.path("text").asText();
                if (!value.isBlank()) passages.add(new Passage(page.path("location").asText(), value,
                    page.path("method").asText()));
            }
            return passages;
        }
    }

    private List<Passage> plainText(byte[] bytes) {
        String text;
        try {
            text = java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                .decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        } catch (java.nio.charset.CharacterCodingException error) {
            text = new String(bytes, java.nio.charset.Charset.forName("GB18030"));
        }
        String[] lines = text.replaceFirst("^\uFEFF", "").split("\\R");
        List<Passage> chunks = new ArrayList<>();
        StringBuilder content = new StringBuilder();
        int start = 1;
        for (int i = 0; i < lines.length; i++) {
            if (content.length() > 3600) {
                chunks.add(new Passage("第 " + start + "–" + i + " 行", content.toString(), "text"));
                content.setLength(0);
                start = i + 1;
            }
            content.append(lines[i]).append('\n');
        }
        if (!content.toString().isBlank()) chunks.add(new Passage("第 " + start + "–" + lines.length + " 行", content.toString(), "text"));
        return chunks;
    }

    private List<Passage> workbook(byte[] bytes) throws IOException {
        List<Passage> passages = new ArrayList<>();
        DataFormatter formatter = new DataFormatter(Locale.SIMPLIFIED_CHINESE);
        formatter.setUseCachedValuesForFormulaCells(true);
        try (var book = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
            for (var sheet : book) {
                StringBuilder group = new StringBuilder();
                int start = 0;
                int end = 0;
                for (Row row : sheet) {
                    List<String> cells = new ArrayList<>();
                    for (int i = 0; i < row.getLastCellNum(); i++) {
                        Cell cell = row.getCell(i);
                        cells.add(cell == null ? "" : formatter.formatCellValue(cell));
                    }
                    if (cells.stream().allMatch(String::isBlank)) continue;
                    int number = row.getRowNum() + 1;
                    String line = number + " | " + String.join(" | ", cells) + "\n";
                    if (!group.isEmpty() && group.length() + line.length() > 3800) {
                        passages.add(sheetPassage(sheet.getSheetName(), start, end, group));
                        group.setLength(0);
                    }
                    if (group.isEmpty()) start = number;
                    group.append(line);
                    end = number;
                }
                if (!group.isEmpty()) passages.add(sheetPassage(sheet.getSheetName(), start, end, group));
            }
        }
        return passages;
    }

    private Passage sheetPassage(String sheet, int start, int end, StringBuilder text) {
        return new Passage("工作表 " + sheet + " 第 " + start + "–" + end + " 行", text.toString(), "spreadsheet");
    }

    public byte[] export(String name, String period, List<Chapter> chapters, Long elapsedMs) throws IOException {
        try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            addHeadingStyles(document);
            XWPFParagraph title = document.createParagraph();
            title.setAlignment(ParagraphAlignment.CENTER);
            var titleRun = title.createRun();
            titleRun.setBold(true);
            titleRun.setFontSize(20);
            titleRun.setText(name.endsWith("募集说明书") ? name : name + "募集说明书");
            paragraph(document, period + "  " + (chapters.stream().allMatch(Chapter::reviewed) ? "已审核稿" : "人工审核稿"));
            paragraph(document, elapsedMs == null ? "生成时长：未记录"
                : String.format(java.util.Locale.ROOT, "生成时长：%.1f 秒", elapsedMs / 1000.0));
            XWPFParagraph contents = document.createParagraph();
            contents.createRun().setText("目录");
            for (Chapter chapter : chapters) paragraph(document, chapter.title());
            writeChapters(document, chapters, false);
            document.write(output);
            return output.toByteArray();
        }
    }

    public byte[] exportClient(List<Chapter> raw) throws IOException {
        List<Chapter> chapters = ProspectusClientPublication.chapters(raw);
        if (chapters.isEmpty()) throw new ServiceException("当前任务没有可下载的正式正文");
        try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            addHeadingStyles(document);
            writeChapters(document, chapters, true);
            document.write(output);
            return output.toByteArray();
        }
    }

    private void writeChapters(XWPFDocument document, List<Chapter> chapters, boolean bodyOnly) {
        for (Chapter chapter : chapters) {
            XWPFParagraph heading = document.createParagraph();
            heading.setStyle("Heading1");
            heading.setPageBreak(!bodyOnly || chapter != chapters.get(0));
            heading.createRun().setText(chapter.title());
            if (!bodyOnly && !chapter.reviewed()) paragraph(document, "章节审核状态：待审核");
            for (Block block : chapter.blocks()) {
                if (block.heading()) {
                    XWPFParagraph sub = document.createParagraph();
                    int level = block.outlineLevel() == null ? 1 : Math.max(1, Math.min(3, block.outlineLevel()));
                    sub.setStyle("Heading" + (level + 1));
                    sub.createRun().setText(block.text());
                    continue;
                }
                if (!bodyOnly && block.missing()) {
                    var note = document.createParagraph().createRun();
                    note.setBold(true);
                    note.setColor("A84116");
                    note.setText("【" + MISSING + "】" + block.note());
                }
                if (block.table()) {
                    writeTable(document, block.rows());
                } else {
                    for (String line : block.text().split("\\R", -1)) paragraph(document, line);
                }
                if (!bodyOnly && !block.sources().isEmpty()) paragraph(document, "材料依据：" + String.join("、", block.sources()));
            }
        }
    }

    private void addHeadingStyles(XWPFDocument document) {
        addHeadingStyle(document, "Heading1", "heading 1", 0, 32);
        addHeadingStyle(document, "Heading2", "heading 2", 1, 27);
        addHeadingStyle(document, "Heading3", "heading 3", 2, 24);
        addHeadingStyle(document, "Heading4", "heading 4", 3, 22);
    }

    private void addHeadingStyle(XWPFDocument document, String id, String name, int level, int size) {
        var styles = document.getStyles() == null ? document.createStyles() : document.getStyles();
        var style = org.openxmlformats.schemas.wordprocessingml.x2006.main.CTStyle.Factory.newInstance();
        style.setStyleId(id);
        style.setType(STStyleType.PARAGRAPH);
        style.addNewName().setVal(name);
        CTPPrGeneral props = style.addNewPPr();
        props.addNewKeepNext();
        props.addNewOutlineLvl().setVal(java.math.BigInteger.valueOf(level));
        var run = style.addNewRPr();
        run.addNewB();
        run.addNewSz().setVal(java.math.BigInteger.valueOf(size));
        styles.addStyle(new org.apache.poi.xwpf.usermodel.XWPFStyle(style));
    }

    private void paragraph(XWPFDocument document, String value) {
        document.createParagraph().createRun().setText(value);
    }

    private void writeTable(XWPFDocument document, List<List<String>> rows) {
        if (rows.isEmpty()) return;
        int width = rows.stream().mapToInt(List::size).max().orElse(1);
        XWPFTable table = document.createTable(rows.size(), width);
        table.setWidth("100%");
        for (int r = 0; r < rows.size(); r++) {
            XWPFTableRow row = table.getRow(r);
            row.setCantSplitRow(true);
            if (r == 0) row.setRepeatHeader(true);
            for (int c = 0; c < rows.get(r).size(); c++) {
                var cell = row.getCell(c);
                var run = cell.getParagraphs().get(0).createRun();
                run.setBold(r == 0);
                run.setFontSize(10);
                run.setText(rows.get(r).get(c));
            }
        }
    }
}

