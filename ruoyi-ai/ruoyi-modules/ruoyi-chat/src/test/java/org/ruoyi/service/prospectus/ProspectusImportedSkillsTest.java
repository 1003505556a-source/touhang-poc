package org.ruoyi.service.prospectus;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.nio.file.Path;
import java.sql.ResultSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("dev")
class ProspectusImportedSkillsTest {
    @Test
    void usesDatabasePackageForBothDraftingPaths(@TempDir Path root) {
        Map<String, String> content = Map.of("chapter-two-risk-generation-spec", "# 第二章新规则",
            "chapter-five-issuer-generation-spec", "# 第五章新规则");
        JdbcTemplate jdbc = new JdbcTemplate() {
            @Override
            public <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
                assertTrue(sql.contains("ORDER BY version_no DESC LIMIT 1"));
                String code = (String) args[0];
                if (!content.containsKey(code)) return List.of();
                ResultSet row = mock(ResultSet.class);
                try {
                    when(row.getInt(1)).thenReturn(1);
                    when(row.getString(2)).thenReturn(content.get(code));
                    when(row.getString(3)).thenReturn("{\"skill_name\":\"" + code + "\"}");
                    return List.of(mapper.mapRow(row, 0));
                } catch (java.sql.SQLException error) {
                    throw new AssertionError(error);
                }
            }
        };
        var imported = new ProspectusImportedSkills(root.toString(), jdbc);
        var draft = new ProspectusClientDraft(null, null, imported);
        assertTrue(draft.rules().get(ProspectusClientDraft.RISK).contains("# 第二章新规则"));
        assertTrue(draft.rules().get(ProspectusClientDraft.ISSUER).contains("# 第五章新规则"));
        assertTrue(imported.forChapter("二", "旧规则").contains("chapter-two-risk-generation-spec · V1"));
        assertTrue(imported.forChapter("五", "旧规则").contains("chapter-five-issuer-generation-spec · V1"));
        assertFalse(imported.forChapter("五", "旧规则").contains("旧规则"));
    }
}
