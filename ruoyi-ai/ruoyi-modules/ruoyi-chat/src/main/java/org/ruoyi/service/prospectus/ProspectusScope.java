package org.ruoyi.service.prospectus;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.ruoyi.service.prospectus.ProspectusContent.*;

final class ProspectusScope {
    static final List<String> NUMBERS = List.of("二", "五", "六", "七");
    private static final Pattern CHAPTER = Pattern.compile("^第\\s*([二五六七2567])\\s*章");
    private static final Pattern TOP = Pattern.compile("^[一二三四五六七八九十]+[、.]");
    private static final Pattern SUB = Pattern.compile("^[（(][一二三四五六七八九十]+[）)]");

    static String number(Chapter chapter) {
        var matcher = CHAPTER.matcher(chapter.title().strip());
        if (!matcher.find()) return "";
        return switch (matcher.group(1)) {
            case "2" -> "二";
            case "5" -> "五";
            case "6" -> "六";
            case "7" -> "七";
            default -> matcher.group(1);
        };
    }

    static List<Chapter> focus(List<Chapter> outline) {
        List<Chapter> result = new ArrayList<>();
        for (Chapter chapter : outline) {
            String number = number(chapter);
            List<Block> blocks = switch (number) {
                case "二" -> section(chapter, List.of("发行人相关的风险", "发行人相关风险"), TOP);
                case "五" -> section(chapter, List.of("发行人主营业务情况", "主营业务情况", "主营业务状况"), SUB);
                case "六" -> chapter.blocks();
                case "七" -> section(chapter, List.of("发行人直接债务融资工具发行及偿还情况",
                    "直接债务融资工具发行及偿还情况", "债券偿还情况"), TOP);
                default -> List.of();
            };
            if (!blocks.isEmpty()) {
                String title = switch (number) {
                    case "二" -> chapter.title() + " — 发行人相关的风险";
                    case "五" -> chapter.title() + " — 发行人主营业务情况";
                    case "七" -> chapter.title() + " — 发行人直接债务融资工具发行及偿还情况";
                    default -> chapter.title();
                };
                result.add(new Chapter(chapter.id(), title, blocks, chapter.reviewed(), chapter.sourceRevision()));
            }
        }
        return List.copyOf(result);
    }

    private static List<Block> section(Chapter chapter, List<String> names, Pattern sibling) {
        int start = -1;
        List<Block> blocks = chapter.blocks();
        for (int i = 0; i < blocks.size(); i++) {
            Block block = blocks.get(i);
            if (!block.heading()) continue;
            String text = block.text().replaceAll("\\s+", "");
            if (start < 0 && names.contains(SUB.matcher(TOP.matcher(text).replaceFirst("")).replaceFirst(""))) {
                start = i;
            } else if (start >= 0 && (TOP.matcher(text).find() || sibling.matcher(text).find())) {
                return blocks.subList(start, i);
            }
        }
        return start < 0 ? List.of() : blocks.subList(start, blocks.size());
    }

    private ProspectusScope() { }
}

