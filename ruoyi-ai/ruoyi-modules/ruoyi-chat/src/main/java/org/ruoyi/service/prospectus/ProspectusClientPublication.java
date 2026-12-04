package org.ruoyi.service.prospectus;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.ruoyi.service.prospectus.ProspectusContent.Block;
import static org.ruoyi.service.prospectus.ProspectusContent.Chapter;

final class ProspectusClientPublication {
    private static final Pattern EDITORIAL_HEADING = Pattern.compile(
        "待核|待补|需补充|核对事项|审核状态|证据清单|材料依据|资料来源|参考文献|引用说明|撰写说明|生成说明|数据来源|资料清单");
    private static final Pattern EDITORIAL_SENTENCE = Pattern.compile(
        "待(?:补充?|核实?|核验|确认|提供|取得|查证|落实|审阅|补齐)|"
        + "需(?:补充|进一步核(?:实|查|对)|发行人确认|另行核实)|"
        + "(?:上传|现有|所附|目前|当前)?(?:材料|底稿|报表|年报|原表|附注|审计报告|发行文件|报告|资料|文件)"
        + "\\s*(?:中)?(?:未(?:完整|明确|正式|具体|充分|进一步)?(?:提供|披露|列示|列明|载明|见|能取得|包含)|无法(?:核实|确认|计算)|尚未(?:提供|披露|取得)|不足)|"
        + "(?:缺少|缺乏|未获|未取得|未提供)(?:足够|相关|相应|对应|正式|完整|明确|必要|最新|具体|可用|可靠|专项)*"
        + "(?:材料|底稿|证据|资料|文件|审计报告|条款|数据|信息)|"
        + "(?:尚)?未(?:提供|取得|获得|收到|获取)[^。！？；，,]{0,48}(?:文件|资料|材料|原件|证据|报告|说明)|"
        + "以[^。！？；，,]{0,45}(?:披露|公告|正式文件|书面确认)为准|"
        + "无法(?:确认|核实|核对|判断|计算|确定)|(?:根据|以)[^。！？；]{0,25}(?:最终披露|最终文件|最终发行文件)为准|"
        + "暂(?:不作结论|无法核实|无资料|未能核实|缺相关)|截至本稿|本稿|初稿|审阅稿|生成时长|章节审核状态");
    private static final Pattern UNDISCLOSED = Pattern.compile(
        "(?:尚)?未(?:完整|明确|正式|具体|充分|进一步|单独)?(?:披露|提供|取得|列明|列示|载明|填列|填写|填报|注明|明确)(?:[。！？；，,]|$)");
    private static final Pattern UNDISCLOSED_TAIL = Pattern.compile(
        "[，,、；;][^，,、；;。！？\\n]{1,95}(?:尚)?未(?:完整|明确|正式|具体|充分|进一步|单独)?"
        + "(?:披露|提供|取得|列明|列示|载明|填列|填写|填报|注明|明确)(?=[。！？；，,]|$)");
    private static final Pattern SOURCE_LINE = Pattern.compile(
        "^\\s*(?:[【\\[(（]\\s*)?(?:资料来源|数据来源|材料依据|引用来源|证据来源|证据引用|来源|依据|证据)\\s*[:：]");
    private static final Pattern INLINE_REFERENCE = Pattern.compile(
        "(?:\\[|【|（|\\()\\s*(?:M\\d+-\\d+(?:\\s*[,，、]\\s*M\\d+-\\d+)*|"
        + "(?:资料来源|数据来源|材料依据|引用来源|证据来源|证据引用|来源|依据)\\s*[:：][^\\]】）)\\n]*)\\s*(?:\\]|】|）|\\))");
    private static final Pattern TAIL_REFERENCE = Pattern.compile(
        "[，,、（(；;\\s]+(?:材料依据|资料来源|数据来源|引用来源|证据来源|证据引用|来源)\\s*[:：][^。！？；\\n]*");
    private static final Pattern SOURCE_ID = Pattern.compile(
        "[，,、\\s]*(?:(?:材料依据|资料来源|数据来源|来源|依据|出处|参见|见)\\s*(?:为|[:：])?\\s*)?"
        + "(?<![A-Za-z0-9])M\\d+-\\d+(?:\\s*[,，、]\\s*M\\d+-\\d+)*");
    private static final Pattern EDITORIAL_INTRO = Pattern.compile(
        "^\\s*(?:现有|所附|上传|当前)?(?:材料|底稿|现有证据)(?:仅能|仅|可|能够)?"
        + "(?:支持|证实|证明|核实|确认|佐证)(?:的)?(?:部分|下列|以下|已知)?(?:事实|内容|结论)?\\s*[:：]\\s*");
    private static final Pattern SOURCE_POSITION = Pattern.compile(
        "(?:（[^（）\\n]{0,150}\\.(?:pdf|xlsx?|docx?|txt|csv)[^（）\\n]{0,40}）|"
        + "\\([^()\\n]{0,150}\\.(?:pdf|xlsx?|docx?|txt|csv)[^()\\n]{0,40}\\)|"
        + "[（(](?:[^（）()\\n]{0,32}(?:报告|报表|附注|材料|底稿|文件)\\s*)?第\\s*\\d+(?:\\s*[–—\\-至~]\\s*\\d+)?\\s*页[）)])",
        Pattern.CASE_INSENSITIVE);
    private static final Pattern PLACEHOLDER = Pattern.compile(
        "^(?:[—–－-]+|/|N/?A|未知|暂无|未披露|无资料|资料不足|尚不明确|未提供|暂缺|不详|未见披露)$",
        Pattern.CASE_INSENSITIVE);

    private static final Pattern NUMBERED_SECTION = Pattern.compile("^[一二三四五六七八九十]+、\\s*");
    private static final Pattern NUMBERED_GROUP = Pattern.compile("^[（(][一二三四五六七八九十]+[）)]\\s*");
    private static final Pattern NUMBERED_TOOL_RISK = Pattern.compile("^\\d+\\.\\d+\\s*");
    private static final Pattern NUMBERED_RISK = Pattern.compile("^\\d+、\\s*");
    private static final String[] NUMERALS = {"一", "二", "三", "四", "五", "六", "七", "八", "九", "十", "十一", "十二"};

    private ProspectusClientPublication() {}

    static List<Chapter> chapters(List<Chapter> raw) {
        List<Chapter> result = new ArrayList<>();
        for (Chapter chapter : raw) {
            List<Block> blocks = body(chapter.blocks());
            if (!blocks.isEmpty()) result.add(new Chapter(chapter.id(), chapter.title(), renumber(blocks), true, chapter.sourceRevision()));
        }
        return result;
    }

    static List<Block> body(List<Block> blocks) {
        List<Block> result = new ArrayList<>();
        List<Block> headings = new ArrayList<>();
        int excludedLevel = Integer.MAX_VALUE;
        for (Block block : blocks) {
            if (block.heading()) {
                int level = level(block);
                if (level > excludedLevel) continue;
                excludedLevel = Integer.MAX_VALUE;
                headings.removeIf(heading -> level(heading) >= level);
                if (block.missing() || EDITORIAL_HEADING.matcher(block.text()).find()) {
                    excludedLevel = level;
                    continue;
                }
                headings.add(new Block(block.id(), block.kind(), block.text(), List.of(), false, "", List.of(), block.outlineLevel()));
            } else if (excludedLevel == Integer.MAX_VALUE && !block.missing()) {
                List<List<String>> rows = block.table() ? cleanRows(block.rows()) : List.of();
                String text = block.table() ? "" : cleanText(block.text());
                if (text.isEmpty() && rows.isEmpty()) continue;
                result.addAll(headings);
                headings.clear();
                result.add(new Block(block.id(), block.kind(), text, rows, false, "", List.of(), block.outlineLevel()));
            }
        }
        return List.copyOf(result);
    }

    static String cleanText(String value) {
        if (value == null || value.isBlank()) return "";
        List<String> paragraphs = new ArrayList<>();
        for (String rawLine : value.lines().toList()) {
            if (SOURCE_LINE.matcher(rawLine).find() || EDITORIAL_HEADING.matcher(rawLine).lookingAt()) continue;
            String line = INLINE_REFERENCE.matcher(rawLine).replaceAll("");
            line = SOURCE_POSITION.matcher(line).replaceAll("");
            line = TAIL_REFERENCE.matcher(line).replaceAll("");
            line = SOURCE_ID.matcher(line).replaceAll("");
            line = EDITORIAL_INTRO.matcher(line).replaceFirst("");
            String previous;
            do {
                previous = line;
                line = UNDISCLOSED_TAIL.matcher(line).replaceAll("");
            } while (!previous.equals(line));
            StringBuilder paragraph = new StringBuilder();
            for (String sentence : line.split("(?<=[。！？；])")) {
                String cleaned = sentence.strip();
                if (!cleaned.isEmpty() && !SOURCE_LINE.matcher(cleaned).find() && !EDITORIAL_SENTENCE.matcher(cleaned).find()
                    && !UNDISCLOSED.matcher(cleaned).find() && !PLACEHOLDER.matcher(cleaned).matches()) {
                    paragraph.append(cleaned);
                }
            }
            if (!paragraph.isEmpty()) paragraphs.add(paragraph.toString());
        }
        return String.join("\n", paragraphs);
    }

    static List<List<String>> cleanRows(List<List<String>> data) {
        if (data == null || data.isEmpty()) return List.of();
        List<List<String>> rows = new ArrayList<>();
        rows.add(data.get(0).stream().map(ProspectusClientPublication::cleanText).toList());
        for (List<String> row : data.subList(1, data.size())) {
            List<String> cleaned = row.stream().map(ProspectusClientPublication::cleanText).toList();
            if (cleaned.stream().skip(1).anyMatch(cell -> !cell.isBlank())) rows.add(cleaned);
        }
        return rows.size() <= 1 ? List.of() : List.copyOf(rows);
    }

    private static List<Block> renumber(List<Block> blocks) {
        List<Block> result = new ArrayList<>();
        int section = 0;
        int group = 0;
        int item = 0;
        for (Block block : blocks) {
            if (!block.heading()) {
                result.add(block);
                continue;
            }
            String title = block.text();
            if (level(block) == 1 && NUMBERED_SECTION.matcher(title).find() && section < NUMERALS.length) {
                title = NUMERALS[section++] + "、" + NUMBERED_SECTION.matcher(title).replaceFirst("");
                group = 0;
                item = 0;
            } else if (level(block) == 2 && NUMBERED_GROUP.matcher(title).find() && group < NUMERALS.length) {
                title = "（" + NUMERALS[group++] + "）" + NUMBERED_GROUP.matcher(title).replaceFirst("");
                item = 0;
            } else if (level(block) == 2 && NUMBERED_TOOL_RISK.matcher(title).find()) {
                title = "1." + ++item + " " + NUMBERED_TOOL_RISK.matcher(title).replaceFirst("");
            } else if (level(block) == 3 && NUMBERED_RISK.matcher(title).find()) {
                title = ++item + "、" + NUMBERED_RISK.matcher(title).replaceFirst("");
            }
            result.add(new Block(block.id(), block.kind(), title, block.rows(), false, "", List.of(), block.outlineLevel()));
        }
        return result;
    }

    private static int level(Block block) {
        return block.outlineLevel() == null ? 1 : block.outlineLevel();
    }
}
