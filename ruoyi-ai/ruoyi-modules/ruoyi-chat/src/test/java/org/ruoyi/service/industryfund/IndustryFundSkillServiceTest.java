package org.ruoyi.service.industryfund;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import cn.hutool.extra.spring.SpringUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.json.utils.JsonUtils;
import org.ruoyi.domain.dto.industryfund.IndustryFundFieldContractDto;
import org.ruoyi.domain.dto.industryfund.IndustryFundSkillToolDto;
import org.ruoyi.domain.entity.industryfund.IndustryFundSkill;
import org.ruoyi.mapper.industryfund.IndustryFundSkillMapper;
import org.ruoyi.mapper.industryfund.IndustryFundSkillVersionMapper;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("dev")
class IndustryFundSkillServiceTest {
    private final IndustryFundSkillMapper mapper = mock(IndustryFundSkillMapper.class);
    private final IndustryFundSkillVersionMapper versionMapper = mock(IndustryFundSkillVersionMapper.class);
    private final IndustryFundSkillService service = new IndustryFundSkillService(mapper, versionMapper);
    private IndustryFundSkill skill;

    @BeforeAll
    static void setUpJsonContext() {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.getBeanFactory().registerSingleton("objectMapper", new ObjectMapper());
        context.refresh();
        new SpringUtil().setApplicationContext(context);
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        IndustryFundFieldContractDto projectName = contract("projectName", "text", null);
        IndustryFundFieldContractDto ccy = contract("ccy", "select", "option-dictionary");
        IndustryFundSkillToolDto tool = tool("option-dictionary", List.of("ccy"));

        skill = new IndustryFundSkill();
        skill.setId(1L);
        skill.setSkillCode("industry-fund-basic-info");
        skill.setTitle("基本信息");
        skill.setSectionKey("basic");
        skill.setFieldCodesJson(JsonUtils.toJsonString(List.of("projectName", "ccy")));
        skill.setFieldContractsJson(JsonUtils.toJsonString(List.of(projectName, ccy)));
        skill.setToolsJson(JsonUtils.toJsonString(List.of(tool)));
        skill.setInstructions("只依据材料证据抽取。");
        skill.setStatus("0");
        skill.setSortOrder(10);
        skill.setVersionNo(2);
        when(mapper.selectList(any(Wrapper.class))).thenReturn(List.of(skill));
    }

    @Test
    void buildsRuntimeBundleFromCompleteFieldContractsAndTools() {
        IndustryFundSkillService.SkillBundle bundle = service.activeBundle();

        assertEquals(List.of("projectName", "ccy"), new ArrayList<>(bundle.allowedFields()));
        assertEquals("select", bundle.fieldContracts().get("ccy").getType());
        assertEquals("query_industry_fund_options", bundle.tools().get("option-dictionary").getQueryToolName());
        assertTrue(bundle.fieldDefinitionsJson().contains("extractionRule"));
        assertTrue(bundle.prompt().contains("option-dictionary"));
    }

    @Test
    void rejectsSkillThatDoesNotCoverEveryDeclaredPageField() {
        skill.setFieldContractsJson(JsonUtils.toJsonString(List.of(contract("projectName", "text", null))));

        ServiceException error = assertThrows(ServiceException.class, service::activeBundle);

        assertTrue(error.getMessage().contains("缺少=ccy"));
    }

    @Test
    void rejectsSelectFieldWithoutSkillToolBinding() {
        skill.setFieldContractsJson(JsonUtils.toJsonString(List.of(
            contract("projectName", "text", null), contract("ccy", "select", null))));
        skill.setToolsJson("[]");

        ServiceException error = assertThrows(ServiceException.class, service::activeBundle);

        assertTrue(error.getMessage().contains("下拉字段必须指定Skill工具"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void mergesSharedToolDeclaredByMultipleSkills() {
        IndustryFundSkill investment = skill("industry-fund-investment", "investmentRound",
            tool("option-dictionary", List.of("investmentRound")));
        investment.setTitle("投资情况");
        when(mapper.selectList(any(Wrapper.class))).thenReturn(List.of(skill, investment));

        IndustryFundSkillService.SkillBundle bundle = service.activeBundle();

        assertEquals(List.of("ccy", "investmentRound"),
            bundle.tools().get("option-dictionary").getFieldCodes());
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsSharedToolWithDifferentMcpBinding() {
        IndustryFundSkillToolDto conflictingTool = tool("option-dictionary", List.of("investmentRound"));
        conflictingTool.setMcpServerConfigKey("industry.fund.otherOptionMcpUrl");
        IndustryFundSkill investment = skill("industry-fund-investment", "investmentRound", conflictingTool);
        when(mapper.selectList(any(Wrapper.class))).thenReturn(List.of(skill, investment));

        ServiceException error = assertThrows(ServiceException.class, service::activeBundle);

        assertTrue(error.getMessage().contains("同名工具配置不一致"));
    }

    private IndustryFundSkill skill(String skillCode, String fieldCode, IndustryFundSkillToolDto tool) {
        IndustryFundSkill value = new IndustryFundSkill();
        value.setId(2L);
        value.setSkillCode(skillCode);
        value.setTitle(skillCode);
        value.setSectionKey("investment");
        value.setFieldCodesJson(JsonUtils.toJsonString(List.of(fieldCode)));
        value.setFieldContractsJson(JsonUtils.toJsonString(List.of(contract(fieldCode, "select", tool.getToolCode()))));
        value.setToolsJson(JsonUtils.toJsonString(List.of(tool)));
        value.setInstructions("只依据材料证据抽取。");
        value.setStatus("0");
        value.setSortOrder(20);
        value.setVersionNo(2);
        return value;
    }

    private IndustryFundFieldContractDto contract(String fieldCode, String type, String toolCode) {
        IndustryFundFieldContractDto contract = new IndustryFundFieldContractDto();
        contract.setFieldCode(fieldCode);
        contract.setLabel(fieldCode);
        contract.setType(type);
        contract.setRequired(false);
        contract.setReadonly(false);
        contract.setHidden(false);
        contract.setAliases(List.of(fieldCode));
        contract.setDescription("业务含义");
        contract.setExtractionRule("抽取规则");
        contract.setEvidenceRule("证据规则");
        contract.setValueRule("取值规则");
        contract.setGenerationMode("EXTRACTED_ONLY");
        contract.setToolCode(toolCode);
        return contract;
    }

    private IndustryFundSkillToolDto tool(String toolCode, List<String> fieldCodes) {
        IndustryFundSkillToolDto tool = new IndustryFundSkillToolDto();
        tool.setToolCode(toolCode);
        tool.setName("码值工具");
        tool.setType("MCP");
        tool.setMcpServerConfigKey("industry.fund.optionMcpUrl");
        tool.setQueryToolName("query_industry_fund_options");
        tool.setMatchToolName("match_industry_fund_options");
        tool.setFieldCodes(fieldCodes);
        tool.setInstructions("通过MCP查询和匹配码值。");
        return tool;
    }
}
