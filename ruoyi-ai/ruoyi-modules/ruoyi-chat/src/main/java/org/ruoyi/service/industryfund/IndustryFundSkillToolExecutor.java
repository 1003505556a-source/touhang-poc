package org.ruoyi.service.industryfund;

import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.domain.bo.industryfund.IndustryFundOptionQueryBo;
import org.ruoyi.domain.dto.industryfund.IndustryFundFieldContractDto;
import org.ruoyi.domain.dto.industryfund.IndustryFundSkillToolDto;
import org.ruoyi.domain.vo.industryfund.IndustryFundOptionQueryVo;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * Skill 工具执行入口。业务代码只调用 Skill 工具，由工具契约决定实际 MCP 服务和操作名。
 */
@Service
@RequiredArgsConstructor
public class IndustryFundSkillToolExecutor {
    private final IndustryFundSkillService skillService;
    private final IndustryFundOptionMcpGateway optionMcpGateway;

    public IndustryFundOptionQueryVo queryOptions(IndustryFundOptionQueryBo bo) {
        IndustryFundSkillService.SkillBundle bundle = skillService.configuredBundle();
        IndustryFundSkillToolDto tool = requireTool(bundle, bo.getFieldCode());
        return optionMcpGateway.query(tool.getMcpServerConfigKey(), tool.getQueryToolName(), bo);
    }

    public MatchExecution matchOptions(IndustryFundSkillService.SkillBundle bundle,
                                       Map<String, List<String>> candidates) {
        Map<String, Map<String, List<String>>> grouped = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> entry : candidates.entrySet()) {
            IndustryFundSkillToolDto tool = requireTool(bundle, entry.getKey());
            grouped.computeIfAbsent(tool.getToolCode(), ignored -> new LinkedHashMap<>())
                .put(entry.getKey(), entry.getValue());
        }

        List<Map<String, Object>> matches = new ArrayList<>();
        Set<String> staleFields = new LinkedHashSet<>();
        int calls = 0;
        int fallbacks = 0;
        for (Map.Entry<String, Map<String, List<String>>> entry : grouped.entrySet()) {
            IndustryFundSkillToolDto tool = bundle.tools().get(entry.getKey());
            IndustryFundOptionMcpGateway.BatchMatchResult result = optionMcpGateway.match(
                tool.getMcpServerConfigKey(), tool.getMatchToolName(), entry.getValue());
            calls++;
            matches.addAll(result.matches());
            if (result.stale()) {
                fallbacks++;
                staleFields.addAll(entry.getValue().keySet());
            }
        }
        return new MatchExecution(List.copyOf(matches), calls, fallbacks,
            Collections.unmodifiableSet(staleFields));
    }

    private IndustryFundSkillToolDto requireTool(IndustryFundSkillService.SkillBundle bundle, String fieldCode) {
        IndustryFundFieldContractDto contract = bundle.fieldContracts().get(fieldCode);
        if (contract == null) throw new ServiceException("Skill未声明字段契约: " + fieldCode);
        if (!"select".equals(contract.getType()) && !"multi-select".equals(contract.getType())
            && !"tree-select".equals(contract.getType())) {
            throw new ServiceException("字段不是下拉类型，不能调用码值工具: " + fieldCode);
        }
        IndustryFundSkillToolDto tool = bundle.tools().get(contract.getToolCode());
        if (tool == null) throw new ServiceException("字段未绑定有效Skill工具: " + fieldCode);
        return tool;
    }

    public record MatchExecution(List<Map<String, Object>> matches,
                                 int callCount,
                                 int fallbackCount,
                                 Set<String> staleFields) { }
}
