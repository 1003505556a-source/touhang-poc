package org.ruoyi.service.industryfund;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.domain.entity.prompt.AiPrompt;
import org.ruoyi.domain.entity.prompt.AiPromptVersion;
import org.ruoyi.mapper.prompt.AiPromptMapper;
import org.ruoyi.mapper.prompt.AiPromptVersionMapper;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("dev")
class IndustryFundPromptServiceTest {
    private final AiPromptMapper promptMapper = mock(AiPromptMapper.class);
    private final AiPromptVersionMapper versionMapper = mock(AiPromptVersionMapper.class);
    private final IndustryFundPromptService service = new IndustryFundPromptService(promptMapper, versionMapper);
    private AiPromptVersion version;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        AiPrompt prompt = new AiPrompt();
        prompt.setId(1L);
        prompt.setPromptKey(IndustryFundPromptService.PROMPT_KEY);
        prompt.setStatus("PUBLISHED");
        prompt.setActiveVersion(3);
        prompt.setLatestVersion(3);

        version = new AiPromptVersion();
        version.setPromptId(1L);
        version.setVersion(3);
        version.setStatus("PUBLISHED");
        version.setChecksum("checksum-v3");
        version.setContent("system={{ agentSystemPrompt }}\nskill={{skillPrompt}}\nfields={{fieldDefinitions}}\n"
            + "draft={{currentDraft}}\nformat={{formatGuidance}}\nevidence={{documentEvidence}}");

        when(promptMapper.selectOne(any(Wrapper.class))).thenReturn(prompt);
        when(versionMapper.selectOne(any(Wrapper.class))).thenReturn(version);
    }

    @Test
    void rendersThePublishedTemplateWithAllRuntimeVariables() {
        var rendered = service.renderActive(Map.of(
            "agentSystemPrompt", "SYSTEM",
            "skillPrompt", "SKILL",
            "fieldDefinitions", "FIELDS",
            "currentDraft", "{}",
            "formatGuidance", "FORMAT",
            "documentEvidence", "EVIDENCE"));

        assertEquals(3, rendered.version());
        assertEquals("checksum-v3", rendered.checksum());
        assertTrue(rendered.content().contains("system=SYSTEM"));
        assertTrue(rendered.content().contains("evidence=EVIDENCE"));
        assertFalse(rendered.content().contains("{{"));
    }

    @Test
    void reportsAllRuntimeVariablesAsOptional() {
        var detail = service.detail();

        assertTrue(detail.getRequiredVariables().isEmpty());
    }

    @Test
    void rendersTemplateWithoutAnyRuntimePlaceholders() {
        version.setContent("固定智能填单提示词");

        var rendered = service.renderActive(Map.of());

        assertEquals("固定智能填单提示词", rendered.content());
    }

    @Test
    void rendersEmptyVectorRetrievalResultsWithoutError() {
        var rendered = service.renderActive(Map.of(
            "agentSystemPrompt", "SYSTEM",
            "skillPrompt", "SKILL",
            "fieldDefinitions", "FIELDS",
            "currentDraft", "{}",
            "formatGuidance", "",
            "documentEvidence", ""));

        assertTrue(rendered.content().contains("format="));
        assertTrue(rendered.content().contains("evidence="));
        assertFalse(rendered.content().contains("{{"));
    }

    @Test
    void rejectsAnActiveVersionThatIsNotPublished() {
        version.setStatus("DRAFT");

        ServiceException error = assertThrows(ServiceException.class, () -> service.renderActive(Map.of(
            "agentSystemPrompt", "SYSTEM",
            "skillPrompt", "SKILL",
            "fieldDefinitions", "FIELDS",
            "currentDraft", "{}",
            "formatGuidance", "FORMAT",
            "documentEvidence", "EVIDENCE")));

        assertTrue(error.getMessage().contains("不是已发布状态"));
    }
}
