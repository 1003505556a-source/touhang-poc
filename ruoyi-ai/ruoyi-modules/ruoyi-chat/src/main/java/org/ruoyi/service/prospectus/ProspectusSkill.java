package org.ruoyi.service.prospectus;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.json.utils.JsonUtils;
import org.ruoyi.common.satoken.utils.LoginHelper;
import org.ruoyi.common.tenant.helper.TenantHelper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class ProspectusSkill {
    private static final String COMMON = "通用取数与来源";
    private static final Pattern SECTION = Pattern.compile("(?m)^##\\s+([^\\r\\n]+)\\R");
    private static final List<String> REQUIRED = List.of(COMMON, "第二章", "第五章", "第六章", "第七章");
    private final JdbcTemplate jdbc;
    private final ProspectusImportedSkills imported;

    public record Version(int version, String content, String note, String updatedAt, JsonNode dimension) { }
    static final String RENEWAL_NAME = "2025续发募集说明书全文更新";

    public record Choice(String id, String name, int version, String scope) { }
    public record ChapterSkill(String chapter, String code, String title, int version, String content) { }
    public record ChapterSkillEdit(int version, String content) { }
    private static final Map<String, String> CHAPTER_TITLES = Map.of(
        "二", "第二章 · 风险提示及说明", "五", "第五章 · 发行人基本情况",
        "六", "第六章 · 发行人主要财务状况", "七", "第七章 · 直接债务融资工具发行及偿还");

    public List<ChapterSkill> chapterSkills() {
        return ProspectusScope.NUMBERS.stream().map(this::chapterSkill).toList();
    }

    public ChapterSkill saveChapterSkill(String chapter, ChapterSkillEdit edit) {
        return imported.saveChapterSkill(chapterSkill(chapter), edit);
    }

    private ChapterSkill chapterSkill(String chapter) {
        String title = CHAPTER_TITLES.get(chapter);
        if (title == null) throw new ServiceException("章节 Skill 不存在");
        return imported.chapterSkill(chapter, title);
    }

    public List<Choice> choices() {
        List<Version> versions = versions();
        List<Choice> choices = new ArrayList<>();
        if (imported.available()) {
            choices.add(new Choice(ProspectusImportedSkills.LATEST, ProspectusImportedSkills.NAME,
                versions.get(0).version(), ProspectusImportedSkills.LATEST));
        }
        choices.add(new Choice("default", "投行撰写", versions.get(0).version(), "default"));
        versions.stream().filter(version -> version.note().equals("重要提示sikll")).findFirst()
            .ifPresent(version -> choices.add(new Choice("notice", "重要提示sikll", version.version(), "notice")));
        versions.stream().filter(version -> version.note().equals("全量替换skill")).findFirst()
            .ifPresent(version -> choices.add(new Choice("full", "全量替换skill", version.version(), "full")));
        versions.stream().filter(version -> version.note().equals("募集说明书重点字段回填")).findFirst()
            .ifPresent(version -> choices.add(new Choice("backfill", "募集说明书重点字段回填", version.version(), "backfill")));
        versions.stream().filter(version -> version.note().equals(RENEWAL_NAME)).findFirst()
            .ifPresent(version -> choices.add(new Choice("renewal", RENEWAL_NAME, version.version(), "renewal")));
        Version namedRisk = versions.stream().filter(version -> version.note().equals("第二章skill"))
            .findFirst().orElse(null);
        for (Version version : versions) {
            boolean named = version.equals(namedRisk);
            choices.add(new Choice(named ? "risk" : "risk:" + version.version(),
                named ? "第二章skill" : "第二章 · 投行撰写规则", version.version(), "risk"));
        }
        return choices;
    }

    Choice choice(String id) {
        return choices().stream().filter(choice -> choice.id().equals(id)).findFirst()
            .orElseThrow(() -> new ServiceException("所选 Skill 不可用"));
    }

    Rules rules(int number) {
        Version version = versions().stream().filter(value -> value.version() == number).findFirst()
            .orElseThrow(() -> new ServiceException("Skill 版本不存在"));
        return new Rules(version.version(), sections(version.content()));
    }

    Map<String, String> latestRules(List<ProspectusContent.Chapter> chapters, int version) {
        Rules core = rules(version);
        Map<String, String> result = new LinkedHashMap<>();
        for (var chapter : chapters) {
            String number = ProspectusScope.number(chapter);
            result.put(chapter.id(), imported.forChapter(number, core.forChapter(number)));
        }
        return result;
    }

    String scopedRules(String id, int number) {
        Version version = versions().stream().filter(value -> value.version() == number).findFirst()
            .orElseThrow(() -> new ServiceException("Skill 版本不存在"));
        if ("full".equals(id) || "backfill".equals(id) || "renewal".equals(id)) {
            String name = switch (id) {
                case "full" -> "全量替换skill";
                case "renewal" -> RENEWAL_NAME;
                default -> "募集说明书重点字段回填";
            };
            String title = "# " + name;
            var firstSection = SECTION.matcher(version.content());
            if (!name.equals(version.note()) || !version.content().startsWith(title) || !firstSection.find()) {
                throw new ServiceException("所选 Skill 缺少生成规则");
            }
            return version.content().substring(title.length(), firstSection.start()).strip();
        }
        String name = "notice".equals(id) ? "重要提示sikll" : "第二章skill";
        if ("risk".equals(id) && !name.equals(version.note())) {
            return new Rules(version.version(), sections(version.content())).forChapter("二");
        }
        if (!name.equals(version.note())) throw new ServiceException("Skill 与版本不匹配");
        var matcher = Pattern.compile("(?ms)^### " + Pattern.quote(name) + "\\R(.*?)(?=^#{1,3}\\s|\\z)")
            .matcher(version.content());
        if (!matcher.find()) throw new ServiceException("所选 Skill 缺少生成规则");
        return matcher.group(1).strip();
    }

    public record Edit(int version, String content, String note, JsonNode dimension) { }
    public record Rules(int version, Map<String, String> sections) {
        String forChapter(String number) {
            return "Skill 版本 " + version + "\n通用规则\n" + sections.get(COMMON)
                + "\n本章取数条件与来源\n" + sections.get("第" + number + "章");
        }
    }

    public List<Version> versions() {
        List<Version> values = new ArrayList<>(jdbc.query("""
            SELECT version_no, content, change_note, updated_at, dimension FROM biz_prospectus_skill
            WHERE tenant_id=? ORDER BY version_no DESC
            """, (row, i) -> new Version(row.getInt(1), row.getString(2), row.getString(3),
            row.getTimestamp(4).toLocalDateTime().toString(),
            readDimension(row.getString(5))), tenant()));
        try {
            values.add(new Version(1, new ClassPathResource("skills/prospectus-writing/SKILL.md")
                .getContentAsString(StandardCharsets.UTF_8), "初始取数规则", "", null));
        } catch (IOException error) {
            throw new ServiceException("无法读取初始投行撰写 Skill");
        }
        return values;
    }

    public Version save(Edit edit) {
        if (edit == null) throw new ServiceException("请提交 Skill 内容");
        Version current = versions().get(0);
        JsonNode dimension = edit.dimension() == null ? current.dimension() : edit.dimension();
        return save(edit, current, dimension);
    }

    private Version save(Edit edit, Version current, JsonNode dimension) {
        validateDimension(dimension);
        Map<String, String> validated = sections(edit.content());
        if (validated.size() != REQUIRED.size()) throw new ServiceException("Skill 须包含通用规则与四章取数条件");
        if (current.version() != edit.version()) throw conflict();
        String note = edit.note() == null ? "" : edit.note().strip();
        if (note.length() > 200) throw new ServiceException("变更说明最多 200 字");
        try {
            jdbc.update("""
                INSERT INTO biz_prospectus_skill(tenant_id,version_no,content,change_note,updated_by,dimension)
                VALUES (?,?,?,?,?,?)
                """, tenant(), edit.version() + 1, edit.content(), note, LoginHelper.getUserId(),
                dimension == null ? null : dimension.toString());
        } catch (DuplicateKeyException error) {
            throw conflict();
        }
        return versions().get(0);
    }

    public Version rollback(int sourceVersion, int currentVersion) {
        List<Version> versions = versions();
        Version source = versions.stream().filter(value -> value.version() == sourceVersion)
            .findFirst().orElseThrow(() -> new ServiceException("Skill 版本不存在"));
        return save(new Edit(currentVersion, source.content(), "回退至版本 " + sourceVersion, source.dimension()),
            versions.get(0), source.dimension());
    }

    private JsonNode readDimension(String json) {
        if (json == null) return null;
        try {
            return JsonUtils.getObjectMapper().readTree(json);
        } catch (IOException error) {
            throw new ServiceException("无法读取投行撰写结构化配置");
        }
    }

    private void validateDimension(JsonNode dimension) {
        if (dimension == null) return;
        if (!dimension.isObject() || dimension.toString().length() > 24000
            || !"ppn-prospectus-writing".equals(dimension.path("skill_name").asText())
            || !dimension.path("order").isIntegralNumber() || dimension.path("order").asInt() != 1
            || !dimension.path("title").isTextual() || dimension.path("title").asText().isBlank()
            || !dimension.path("purpose").isTextual() || dimension.path("purpose").asText().isBlank()) {
            throw new ServiceException("请检查 dimension.json 中的编码、执行顺序、名称和撰写目标");
        }
        JsonNode keywords = dimension.path("page_keywords");
        if (!keywords.isArray() || keywords.isEmpty()) {
            throw new ServiceException("请填写证据页关键词");
        }
        for (JsonNode keyword : keywords) {
            if (!keyword.isTextual() || keyword.asText().isBlank()) {
                throw new ServiceException("证据页关键词须为非空字符串");
            }
        }
    }

    public Rules active() {
        Version version = versions().get(0);
        return new Rules(version.version(), sections(version.content()));
    }

    private Map<String, String> sections(String content) {
        if (content == null || content.isBlank() || content.length() > 24000) {
            throw new ServiceException("Skill 内容须为 1–24000 字");
        }
        var matcher = SECTION.matcher(content);
        Map<String, String> sections = new LinkedHashMap<>();
        String previous = null;
        int start = 0;
        while (matcher.find()) {
            if (previous != null) putSection(sections, previous, content.substring(start, matcher.start()));
            previous = matcher.group(1).strip();
            start = matcher.end();
        }
        if (previous != null) putSection(sections, previous, content.substring(start));
        if (!sections.keySet().containsAll(REQUIRED)) {
            throw new ServiceException("请保留“通用取数与来源”和第二、五、六、七章的二级标题及内容");
        }
        return Map.copyOf(sections);
    }

    private void putSection(Map<String, String> sections, String key, String text) {
        if (!REQUIRED.contains(key) || text.isBlank() || sections.putIfAbsent(key, text.strip()) != null) {
            throw new ServiceException("Skill 二级标题无效或重复，标题下须填写取数规则");
        }
    }

    private String tenant() {
        String id = TenantHelper.getTenantId();
        return id == null || id.isBlank() ? "000000" : id;
    }

    private ServiceException conflict() {
        return new ServiceException("Skill 版本已更新，请刷新后再保存");
    }
}

