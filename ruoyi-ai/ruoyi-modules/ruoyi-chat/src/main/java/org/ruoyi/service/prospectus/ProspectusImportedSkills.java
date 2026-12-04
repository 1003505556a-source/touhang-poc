package org.ruoyi.service.prospectus;

import org.ruoyi.common.core.exception.ServiceException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

@Component
final class ProspectusImportedSkills {
    static final String LATEST = "latest";
    static final String NAME = "投行撰写 · 第二、五、六、七章";
    private static final String GENERAL = "bond-prospectus-writer";
    private static final String RISK_SPEC = "chapter-two-risk-generation-spec";
    private static final Map<String, String> DATABASE_SPECS = Map.of(
        "二", RISK_SPEC, "五", "chapter-five-issuer-generation-spec",
        "六", "draft-cn-bond-chapter-six", "七", "draft-cn-bond-chapter-seven-debt");
    private static final Map<String, String> CHAPTER_SKILLS = Map.of(
        "二", "draft-cn-bond-chapter-two-risk",
        "五", "draft-cn-bond-chapter-five-business",
        "六", "draft-cn-bond-chapter-six",
        "七", "draft-cn-bond-chapter-seven-debt");
    private static final Map<String, String> GENERAL_REFERENCE = Map.of("二", "01-", "五", "02-", "六", "03-", "七", "04-");
    private static final int MAX_TEXT_BYTES = 1_000_000;
    private final Path root;
    private final JdbcTemplate jdbc;

    ProspectusImportedSkills(@Value("${prospectus.skills.directory:../ruoyi-admin-main/apps/web-antd/src/views/skill/prospectus/imported}")
                             String configuredPath, JdbcTemplate jdbc) {
        root = Path.of(configuredPath);
        this.jdbc = jdbc;
    }

    boolean available() {
        return Files.isReadable(bundle(GENERAL))
            && CHAPTER_SKILLS.values().stream().allMatch(code -> Files.isReadable(bundle(code)));
    }

    String materialRiskRules() {
        String rules = materialRules("二");
        if (rules != null) return rules;
        if (!Files.isReadable(bundle(RISK_SPEC))) return null;
        return pack(RISK_SPEC, name -> false)
            .replace("\nreferences/dimension.json\n", "\n结构化配置\n");
    }

    String materialRules(String number) {
        PackageRule rule = databaseRule(number);
        return rule == null ? null : rule.markdown() + "\n\n结构化配置\n" + rule.dimension();
    }

    String forChapter(String number, String baseRules) {
        String chapterCode = CHAPTER_SKILLS.get(number);
        if (chapterCode == null) throw new ServiceException("未找到对应章节的最新撰写 Skill");
        String prefix = GENERAL_REFERENCE.get(number);
        PackageRule database = databaseRule(number);
        if (database != null && ("二".equals(number) || "五".equals(number))) {
            return """
                本章采用已导入的专项生成规范。遵从系统定义的章节范围、模板更新范围、输出结构及证据校验。
                规范中的示例及历史数据只能辅助理解。本期证据以项目已上传材料为准。
                """ + "\n" + database.markdown() + "\n结构化配置\n" + database.dimension();
        }
        return """
            模板允许更新的范围、输出 JSON 约定和本期证据要求以系统规则为准。
            具体取数和披露按对应章节 Skill 执行，再参考总撰写 Skill 和核心规则。
            Skill 中的案例、示例页码和历史金额仅用于理解方法，不能作为本期证据。
            本流程只能使用已上传证据。无法核实的法规或事实标记待核，禁止假称已经查询。
            """ + "\n" + pack(chapterCode, name -> true, database == null ? null : database.markdown())
            + "\n" + pack(GENERAL, name -> name.startsWith(prefix) || name.startsWith("00-") || name.startsWith("05-"))
            + "\n核心取数规则\n" + baseRules;
    }

    ProspectusSkill.ChapterSkill chapterSkill(String number, String title) {
        String code = DATABASE_SPECS.get(number);
        if (code == null) throw new ServiceException("章节 Skill 不存在");
        PackageRule database = databaseRule(number);
        if (database != null) return new ProspectusSkill.ChapterSkill(number, code, title, database.version(), database.content());
        if ("二".equals(number) || "五".equals(number)) throw new ServiceException(title + "的 SQL Skill 尚未导入");
        try (ZipFile zip = new ZipFile(bundle(code).toFile(), StandardCharsets.UTF_8)) {
            return new ProspectusSkill.ChapterSkill(number, code, title, 1, read(zip, "SKILL.md"));
        } catch (IOException error) {
            throw new ServiceException("无法读取" + title + "的初始 Skill");
        }
    }

    ProspectusSkill.ChapterSkill saveChapterSkill(ProspectusSkill.ChapterSkill current,
                                                   ProspectusSkill.ChapterSkillEdit edit) {
        if (edit == null || edit.content() == null || edit.content().isBlank()
            || edit.content().getBytes(StandardCharsets.UTF_8).length > MAX_TEXT_BYTES) {
            throw new ServiceException("请填写有效的 Skill Markdown，文件大小不能超过 1 MB");
        }
        if (edit.version() != current.version()) throw new ServiceException("Skill 已更新，请刷新后再修改");
        if (edit.content().equals(current.content())) return current;
        PackageRule stored = databaseRule(current.chapter());
        int storedVersion = stored == null ? 1 : stored.version();
        if (storedVersion != current.version()) throw new ServiceException("Skill 已更新，请刷新后再修改");
        String dimension;
        if (stored != null) {
            dimension = stored.dimension();
        } else {
            try (ZipFile zip = new ZipFile(bundle(current.code()).toFile(), StandardCharsets.UTF_8)) {
                dimension = read(zip, "references/dimension.json");
            } catch (IOException error) {
                throw new ServiceException("无法读取章节 Skill 配置");
            }
        }
        try {
            jdbc.update("""
                INSERT INTO biz_prospectus_skill_package(skill_code,version_no,content,dimension)
                VALUES (?,?,?,?)
                """, current.code(), current.version() + 1, edit.content(), dimension);
        } catch (org.springframework.dao.DuplicateKeyException error) {
            throw new ServiceException("Skill 已更新，请刷新后再修改");
        }
        return new ProspectusSkill.ChapterSkill(current.chapter(), current.code(), current.title(),
            current.version() + 1, edit.content());
    }

    private PackageRule databaseRule(String number) {
        String code = DATABASE_SPECS.get(number);
        if (code == null) return null;
        try {
            return jdbc.query("""
                SELECT version_no, content, dimension
                FROM biz_prospectus_skill_package
                WHERE skill_code=?
                ORDER BY version_no DESC LIMIT 1
                """, (row, index) -> new PackageRule(code, row.getInt(1), row.getString(2), row.getString(3)),
                code).stream().findFirst().orElse(null);
        } catch (BadSqlGrammarException error) {
            // An existing installation can start before the optional package migration is applied.
            if (error.getSQLException() != null && "42S02".equals(error.getSQLException().getSQLState())) return null;
            throw error;
        }
    }

    private record PackageRule(String code, int version, String content, String dimension) {
        String markdown() {
            return "Skill " + code + " · V" + version + "\n" + content;
        }
    }

    private Path bundle(String code) {
        return root.resolve(code).resolve("skill.zip");
    }

    private String pack(String code, Predicate<String> referenceFilter) {
        return pack(code, referenceFilter, null);
    }

    private String pack(String code, Predicate<String> referenceFilter, String override) {
        try (ZipFile zip = new ZipFile(bundle(code).toFile(), StandardCharsets.UTF_8)) {
            StringBuilder rules = new StringBuilder("\nSkill ").append(code).append("\n");
            for (String required : List.of("SKILL.md", "references/dimension.json")) {
                String content = override != null && required.equals("SKILL.md") ? override : read(zip, required);
                rules.append("\n").append(required).append("\n").append(content).append("\n");
            }
            for (ZipEntry entry : zip.stream().filter(file -> !file.isDirectory()).toList()) {
                String name = entry.getName();
                if (name.startsWith("references/") && name.endsWith(".md")
                    && referenceFilter.test(name.substring("references/".length()))) {
                    append(rules, zip, entry);
                }
            }
            return rules.toString();
        } catch (IOException error) {
            throw new ServiceException("无法读取投行撰写 Skill " + code);
        }
    }

    private String read(ZipFile zip, String name) throws IOException {
        var entry = zip.getEntry(name);
        if (entry == null) throw new IOException("Missing " + name);
        try (var input = zip.getInputStream(entry)) {
            byte[] bytes = input.readNBytes(MAX_TEXT_BYTES + 1);
            if (bytes.length > MAX_TEXT_BYTES) throw new IOException("Skill text exceeds size limit");
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    private void append(StringBuilder rules, ZipFile zip, ZipEntry entry) throws IOException {
        rules.append("\n").append(entry.getName()).append("\n").append(read(zip, entry.getName())).append("\n");
    }
}
