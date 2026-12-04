package org.ruoyi.service.prospectus;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.nio.file.Path;
import java.sql.ResultSet;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("dev")
class ProspectusImportedSkillsTest {
    @Test
    void usesDatabasePackageForBothDraftingPaths(@TempDir Path root) {
        Map<String, String> content = new HashMap<>(Map.of("chapter-two-risk-generation-spec", "# 第二章新规则",
            "chapter-five-issuer-generation-spec", "# 第五章新规则"));
        Map<String, Integer> versions = new HashMap<>();
        JdbcTemplate jdbc = new JdbcTemplate() {
            @Override
            public <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
                assertTrue(sql.contains("ORDER BY version_no DESC LIMIT 1"));
                String code = (String) args[0];
                if (!content.containsKey(code)) return List.of();
                ResultSet row = mock(ResultSet.class);
                try {
                    when(row.getInt(1)).thenReturn(versions.getOrDefault(code, 1));
                    when(row.getString(2)).thenReturn(content.get(code));
                    when(row.getString(3)).thenReturn("{\"skill_name\":\"" + code + "\"}");
                    return List.of(mapper.mapRow(row, 0));
                } catch (java.sql.SQLException error) {
                    throw new AssertionError(error);
                }
            }

            @Override
            public int update(String sql, Object... args) {
                assertTrue(sql.contains("INSERT INTO biz_prospectus_skill_package"));
                String code = (String) args[0];
                versions.put(code, (Integer) args[1]);
                content.put(code, (String) args[2]);
                return 1;
            }
        };
        var imported = new ProspectusImportedSkills(root.toString(), jdbc);
        var draft = new ProspectusClientDraft(null, null, imported);
        assertTrue(draft.rules().get(ProspectusClientDraft.RISK).contains("# 第二章新规则"));
        assertTrue(draft.rules().get(ProspectusClientDraft.ISSUER).contains("# 第五章新规则"));
        assertTrue(imported.forChapter("二", "旧规则").contains("chapter-two-risk-generation-spec · V1"));
        assertTrue(imported.forChapter("五", "旧规则").contains("chapter-five-issuer-generation-spec · V1"));
        assertFalse(imported.forChapter("五", "旧规则").contains("旧规则"));
        var fifth = imported.chapterSkill("五", "第五章");
        var saved = imported.saveChapterSkill(fifth, new ProspectusSkill.ChapterSkillEdit(1, "# 修改后的第五章"));
        assertEquals(2, saved.version());
        assertTrue(draft.rules().get(ProspectusClientDraft.ISSUER).contains("# 修改后的第五章"));
        assertTrue(imported.forChapter("五", "旧规则").contains("chapter-five-issuer-generation-spec · V2"));
        assertThrows(org.ruoyi.common.core.exception.ServiceException.class,
            () -> imported.saveChapterSkill(fifth, new ProspectusSkill.ChapterSkillEdit(1, "# 过期写入")));
    }
}
