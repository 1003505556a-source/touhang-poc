package org.ruoyi.service.industryfund;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.ruoyi.domain.bo.industryfund.IndustryFundOptionQueryBo;
import org.ruoyi.domain.dto.industryfund.IndustryFundFieldContractDto;
import org.ruoyi.domain.dto.industryfund.IndustryFundSkillToolDto;
import org.ruoyi.domain.vo.industryfund.IndustryFundOptionQueryVo;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("dev")
class IndustryFundSkillToolExecutorTest {
    private final IndustryFundSkillService skillService = mock(IndustryFundSkillService.class);
    private final IndustryFundOptionMcpGateway gateway = mock(IndustryFundOptionMcpGateway.class);
    private final IndustryFundSkillToolExecutor executor = new IndustryFundSkillToolExecutor(skillService, gateway);

    @Test
    void queryUsesMcpBindingDeclaredByTheFieldSkillTool() {
        IndustryFundSkillService.SkillBundle bundle = bundle();
        when(skillService.configuredBundle()).thenReturn(bundle);
        IndustryFundOptionQueryBo query = new IndustryFundOptionQueryBo();
        query.setFieldCode("companyId");
        IndustryFundOptionQueryVo expected = new IndustryFundOptionQueryVo();
        when(gateway.query("mcp.basic.url", "query_basic_options", query)).thenReturn(expected);

        IndustryFundOptionQueryVo actual = executor.queryOptions(query);

        assertSame(expected, actual);
        verify(gateway).query("mcp.basic.url", "query_basic_options", query);
    }

    @Test
    void matchGroupsFieldsBySkillToolAndReportsStaleFallbacks() {
        IndustryFundSkillService.SkillBundle bundle = bundle();
        Map<String, List<String>> basicCandidates = Map.of("companyId", List.of("某企业"));
        Map<String, List<String>> investmentCandidates = Map.of("ccy", List.of("人民币"));
        when(gateway.match("mcp.basic.url", "match_basic_options", basicCandidates))
            .thenReturn(new IndustryFundOptionMcpGateway.BatchMatchResult(List.of(Map.of("fieldCode", "companyId")), false));
        when(gateway.match("mcp.investment.url", "match_investment_options", investmentCandidates))
            .thenReturn(new IndustryFundOptionMcpGateway.BatchMatchResult(List.of(Map.of("fieldCode", "ccy")), true));
        Map<String, List<String>> candidates = new LinkedHashMap<>();
        candidates.put("companyId", List.of("某企业"));
        candidates.put("ccy", List.of("人民币"));

        IndustryFundSkillToolExecutor.MatchExecution result = executor.matchOptions(bundle, candidates);

        assertEquals(2, result.matches().size());
        assertEquals(2, result.callCount());
        assertEquals(1, result.fallbackCount());
        assertEquals(Set.of("ccy"), result.staleFields());
        verify(gateway).match("mcp.basic.url", "match_basic_options", basicCandidates);
        verify(gateway).match("mcp.investment.url", "match_investment_options", investmentCandidates);
    }

    private IndustryFundSkillService.SkillBundle bundle() {
        IndustryFundFieldContractDto company = contract("companyId", "basic-tool");
        IndustryFundFieldContractDto ccy = contract("ccy", "investment-tool");
        IndustryFundSkillToolDto basic = tool(
            "basic-tool", "mcp.basic.url", "query_basic_options", "match_basic_options", List.of("companyId"));
        IndustryFundSkillToolDto investment = tool(
            "investment-tool", "mcp.investment.url", "query_investment_options",
            "match_investment_options", List.of("ccy"));
        return new IndustryFundSkillService.SkillBundle(
            Set.of("companyId", "ccy"),
            Map.of("companyId", company, "ccy", ccy),
            Map.of("basic-tool", basic, "investment-tool", investment),
            "", "[]", List.of());
    }

    private IndustryFundFieldContractDto contract(String fieldCode, String toolCode) {
        IndustryFundFieldContractDto contract = new IndustryFundFieldContractDto();
        contract.setFieldCode(fieldCode);
        contract.setType("select");
        contract.setToolCode(toolCode);
        return contract;
    }

    private IndustryFundSkillToolDto tool(String code, String configKey, String queryName,
                                          String matchName, List<String> fieldCodes) {
        IndustryFundSkillToolDto tool = new IndustryFundSkillToolDto();
        tool.setToolCode(code);
        tool.setType("MCP");
        tool.setMcpServerConfigKey(configKey);
        tool.setQueryToolName(queryName);
        tool.setMatchToolName(matchName);
        tool.setFieldCodes(fieldCodes);
        return tool;
    }
}
