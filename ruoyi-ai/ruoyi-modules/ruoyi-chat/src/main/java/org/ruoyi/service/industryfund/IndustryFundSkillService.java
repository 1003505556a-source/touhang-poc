package org.ruoyi.service.industryfund;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.core.utils.StringUtils;
import org.ruoyi.common.json.utils.JsonUtils;
import org.ruoyi.domain.bo.industryfund.IndustryFundSkillBo;
import org.ruoyi.domain.dto.industryfund.IndustryFundFieldContractDto;
import org.ruoyi.domain.dto.industryfund.IndustryFundSkillToolDto;
import org.ruoyi.domain.entity.industryfund.IndustryFundSkill;
import org.ruoyi.domain.entity.industryfund.IndustryFundSkillVersion;
import org.ruoyi.domain.vo.industryfund.IndustryFundSkillVersionVo;
import org.ruoyi.domain.vo.industryfund.IndustryFundSkillVo;
import org.ruoyi.mapper.industryfund.IndustryFundSkillMapper;
import org.ruoyi.mapper.industryfund.IndustryFundSkillVersionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@RequiredArgsConstructor
public class IndustryFundSkillService {
    private static final Set<String> FIXED_SKILLS = Set.of(
        "industry-fund-basic-info", "industry-fund-investment", "industry-fund-enterprise-selection");
    private static final Set<String> FIELD_TYPES = Set.of(
        "text", "textarea", "amount", "number", "date", "boolean", "select", "multi-select", "tree-select");
    private static final Set<String> GENERATION_MODES = Set.of("EXTRACTED_ONLY", "EXTRACT_OR_POLISH");

    private final IndustryFundSkillMapper mapper;
    private final IndustryFundSkillVersionMapper versionMapper;

    public List<IndustryFundSkillVo> list(boolean enabledOnly) {
        return mapper.selectList(Wrappers.<IndustryFundSkill>lambdaQuery()
                .eq(enabledOnly, IndustryFundSkill::getStatus, "0")
                .orderByAsc(IndustryFundSkill::getSortOrder).orderByAsc(IndustryFundSkill::getSkillCode))
            .stream().map(this::toVo).toList();
    }

    public IndustryFundSkillVo get(String skillCode) {
        return toVo(require(skillCode));
    }

    @Transactional(rollbackFor = Exception.class)
    public IndustryFundSkillVo update(String skillCode, IndustryFundSkillBo bo) {
        IndustryFundSkill entity = requireFixed(skillCode);
        ContractState state = validateContracts(skillCode, expectedFields(entity), bo.getFieldContracts(), bo.getTools());
        entity.setTitle(bo.getTitle());
        entity.setInstructions(bo.getInstructions());
        entity.setFieldCodesJson(JsonUtils.toJsonString(state.fieldCodes()));
        entity.setFieldContractsJson(JsonUtils.toJsonString(state.fieldContracts()));
        entity.setToolsJson(JsonUtils.toJsonString(state.tools()));
        entity.setSortOrder(bo.getSortOrder() == null ? entity.getSortOrder() : bo.getSortOrder());
        entity.setStatus(StringUtils.defaultIfBlank(bo.getStatus(), entity.getStatus()));
        entity.setVersionNo((entity.getVersionNo() == null ? 0 : entity.getVersionNo()) + 1);
        mapper.updateById(entity);
        saveVersion(entity, bo.getChangeNote());
        return toVo(entity);
    }

    public List<IndustryFundSkillVersionVo> versions(String skillCode) {
        IndustryFundSkill skill = requireFixed(skillCode);
        return versionMapper.selectList(Wrappers.<IndustryFundSkillVersion>lambdaQuery()
                .eq(IndustryFundSkillVersion::getSkillId, skill.getId())
                .orderByDesc(IndustryFundSkillVersion::getVersionNo))
            .stream().map(this::toVersionVo).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public IndustryFundSkillVo rollback(String skillCode, int versionNo) {
        IndustryFundSkill entity = requireFixed(skillCode);
        IndustryFundSkillVersion source = versionMapper.selectOne(Wrappers.<IndustryFundSkillVersion>lambdaQuery()
            .eq(IndustryFundSkillVersion::getSkillId, entity.getId())
            .eq(IndustryFundSkillVersion::getVersionNo, versionNo).last("limit 1"));
        if (source == null) throw new ServiceException("Skill版本不存在");
        IndustryFundSkillVo snapshot = JsonUtils.parseObject(source.getSnapshotJson(), IndustryFundSkillVo.class);
        if (snapshot == null) throw new ServiceException("Skill版本快照无效");
        ContractState state = validateContracts(skillCode, expectedFields(entity),
            snapshot.getFieldContracts(), snapshot.getTools());
        entity.setTitle(snapshot.getTitle());
        entity.setInstructions(snapshot.getInstructions());
        entity.setFieldCodesJson(JsonUtils.toJsonString(state.fieldCodes()));
        entity.setFieldContractsJson(JsonUtils.toJsonString(state.fieldContracts()));
        entity.setToolsJson(JsonUtils.toJsonString(state.tools()));
        entity.setSortOrder(snapshot.getSortOrder());
        entity.setStatus(snapshot.getStatus());
        entity.setVersionNo((entity.getVersionNo() == null ? 0 : entity.getVersionNo()) + 1);
        mapper.updateById(entity);
        saveVersion(entity, "回退自版本 " + versionNo);
        return toVo(entity);
    }

    /** 识别任务只消费启用的 Skill。 */
    public SkillBundle activeBundle() {
        return bundle(true);
    }

    /** 表单下拉工具消费全部已配置 Skill，避免停用抽取 Skill 后人工填单也无法查码值。 */
    public SkillBundle configuredBundle() {
        return bundle(false);
    }

    private SkillBundle bundle(boolean enabledOnly) {
        List<IndustryFundSkillVo> skills = list(enabledOnly);
        if (skills.isEmpty()) throw new ServiceException(enabledOnly ? "没有启用的智能填单Skill" : "没有配置智能填单Skill");
        Set<String> fields = new LinkedHashSet<>();
        Map<String, IndustryFundFieldContractDto> contracts = new LinkedHashMap<>();
        Map<String, IndustryFundSkillToolDto> tools = new LinkedHashMap<>();
        StringBuilder prompt = new StringBuilder();
        List<Map<String, Object>> snapshot = new ArrayList<>();

        for (IndustryFundSkillVo skill : skills) {
            ContractState state = validateContracts(skill.getSkillCode(), skill.getFieldCodes(),
                skill.getFieldContracts(), skill.getTools());
            prompt.append("## ").append(skill.getTitle()).append(" (").append(skill.getSkillCode()).append(")\n")
                .append(skill.getInstructions()).append("\n")
                .append("可用工具:").append(JsonUtils.toJsonString(state.tools())).append("\n");
            for (IndustryFundFieldContractDto contract : state.fieldContracts()) {
                if (!fields.add(contract.getFieldCode())) {
                    throw new ServiceException("多个启用Skill重复声明字段: " + contract.getFieldCode());
                }
                contracts.put(contract.getFieldCode(), contract);
            }
            for (IndustryFundSkillToolDto tool : state.tools()) {
                mergeSharedTool(tools, tool);
            }
            Map<String, Object> versionSnapshot = new LinkedHashMap<>();
            versionSnapshot.put("skillCode", skill.getSkillCode());
            versionSnapshot.put("version", skill.getVersionNo());
            versionSnapshot.put("title", skill.getTitle());
            versionSnapshot.put("fieldContracts", state.fieldContracts());
            versionSnapshot.put("tools", state.tools());
            snapshot.add(versionSnapshot);
        }
        return new SkillBundle(Collections.unmodifiableSet(fields), Collections.unmodifiableMap(contracts),
            Collections.unmodifiableMap(tools), prompt.toString(),
            JsonUtils.toJsonString(new ArrayList<>(contracts.values())), List.copyOf(snapshot));
    }

    /**
     * 多个页面 Skill 可以复用同一个逻辑工具。运行时按 toolCode 合并适用字段，
     * 但同名工具的 MCP 服务及远端工具绑定必须完全一致，避免请求被路由到错误服务。
     */
    private void mergeSharedTool(Map<String, IndustryFundSkillToolDto> tools,
                                 IndustryFundSkillToolDto candidate) {
        IndustryFundSkillToolDto existing = tools.get(candidate.getToolCode());
        if (existing == null) {
            tools.put(candidate.getToolCode(), copyTool(candidate));
            return;
        }
        if (!Objects.equals(existing.getType(), candidate.getType())
            || !Objects.equals(existing.getMcpServerConfigKey(), candidate.getMcpServerConfigKey())
            || !Objects.equals(existing.getQueryToolName(), candidate.getQueryToolName())
            || !Objects.equals(existing.getMatchToolName(), candidate.getMatchToolName())) {
            throw new ServiceException("多个Skill中的同名工具配置不一致: " + candidate.getToolCode());
        }
        LinkedHashSet<String> fieldCodes = new LinkedHashSet<>(existing.getFieldCodes());
        fieldCodes.addAll(candidate.getFieldCodes());
        existing.setFieldCodes(List.copyOf(fieldCodes));
    }

    private IndustryFundSkillToolDto copyTool(IndustryFundSkillToolDto source) {
        IndustryFundSkillToolDto copy = new IndustryFundSkillToolDto();
        copy.setToolCode(source.getToolCode());
        copy.setName(source.getName());
        copy.setType(source.getType());
        copy.setMcpServerConfigKey(source.getMcpServerConfigKey());
        copy.setQueryToolName(source.getQueryToolName());
        copy.setMatchToolName(source.getMatchToolName());
        copy.setFieldCodes(List.copyOf(source.getFieldCodes()));
        copy.setInstructions(source.getInstructions());
        return copy;
    }

    private ContractState validateContracts(String skillCode, List<String> expectedFields,
                                            List<IndustryFundFieldContractDto> inputContracts,
                                            List<IndustryFundSkillToolDto> inputTools) {
        if (inputContracts == null || inputContracts.isEmpty()) {
            throw new ServiceException("Skill " + skillCode + " 未配置完整字段契约，请执行字段契约升级脚本");
        }
        if (expectedFields == null || expectedFields.isEmpty()) {
            throw new ServiceException("Skill " + skillCode + " 未配置字段范围");
        }

        Map<String, IndustryFundFieldContractDto> byCode = new LinkedHashMap<>();
        for (IndustryFundFieldContractDto contract : inputContracts) {
            if (contract == null || StringUtils.isBlank(contract.getFieldCode())) {
                throw new ServiceException("Skill字段契约的 fieldCode 不能为空");
            }
            if (byCode.putIfAbsent(contract.getFieldCode(), contract) != null) {
                throw new ServiceException("Skill字段契约重复: " + contract.getFieldCode());
            }
            validateFieldContract(contract);
        }
        LinkedHashSet<String> expected = new LinkedHashSet<>(expectedFields);
        if (expected.size() != expectedFields.size()) throw new ServiceException("Skill字段范围存在重复字段");
        Set<String> missing = new LinkedHashSet<>(expected);
        missing.removeAll(byCode.keySet());
        Set<String> extra = new LinkedHashSet<>(byCode.keySet());
        extra.removeAll(expected);
        if (!missing.isEmpty() || !extra.isEmpty()) {
            throw new ServiceException("Skill必须覆盖对应页面全部字段；缺少=" + String.join(",", missing)
                + "；多余=" + String.join(",", extra));
        }

        List<IndustryFundSkillToolDto> tools = inputTools == null ? new ArrayList<>() : new ArrayList<>(inputTools);
        Map<String, IndustryFundSkillToolDto> toolsByCode = new LinkedHashMap<>();
        for (IndustryFundSkillToolDto tool : tools) {
            validateTool(tool, expected);
            if (toolsByCode.putIfAbsent(tool.getToolCode(), tool) != null) {
                throw new ServiceException("Skill工具编码重复: " + tool.getToolCode());
            }
        }
        for (IndustryFundFieldContractDto contract : byCode.values()) {
            boolean optionField = "select".equals(contract.getType()) || "multi-select".equals(contract.getType())
                || "tree-select".equals(contract.getType());
            if (optionField && StringUtils.isBlank(contract.getToolCode())) {
                throw new ServiceException("下拉字段必须指定Skill工具: " + contract.getFieldCode());
            }
            if (StringUtils.isNotBlank(contract.getToolCode())) {
                IndustryFundSkillToolDto tool = toolsByCode.get(contract.getToolCode());
                if (tool == null) throw new ServiceException("字段引用了不存在的Skill工具: " + contract.getFieldCode());
                if (!tool.getFieldCodes().contains(contract.getFieldCode())) {
                    throw new ServiceException("Skill工具未声明字段: " + contract.getFieldCode());
                }
            }
        }
        for (IndustryFundSkillToolDto tool : tools) {
            for (String fieldCode : tool.getFieldCodes()) {
                IndustryFundFieldContractDto contract = byCode.get(fieldCode);
                if (contract == null || !tool.getToolCode().equals(contract.getToolCode())) {
                    throw new ServiceException("工具字段与字段契约引用不一致: " + fieldCode);
                }
                if (!"select".equals(contract.getType()) && !"multi-select".equals(contract.getType())
                    && !"tree-select".equals(contract.getType())) {
                    throw new ServiceException("当前仅允许下拉字段绑定码值MCP工具: " + fieldCode);
                }
            }
        }
        List<IndustryFundFieldContractDto> ordered = expectedFields.stream().map(byCode::get).toList();
        return new ContractState(List.copyOf(expectedFields), ordered, List.copyOf(tools));
    }

    private void validateFieldContract(IndustryFundFieldContractDto contract) {
        String fieldCode = contract.getFieldCode();
        requireText(contract.getLabel(), fieldCode + " 的字段名称不能为空");
        if (!FIELD_TYPES.contains(contract.getType())) throw new ServiceException(fieldCode + " 的字段类型无效");
        requireText(contract.getDescription(), fieldCode + " 的业务含义不能为空");
        requireText(contract.getExtractionRule(), fieldCode + " 的抽取规则不能为空");
        requireText(contract.getEvidenceRule(), fieldCode + " 的证据规则不能为空");
        requireText(contract.getValueRule(), fieldCode + " 的取值规则不能为空");
        if (!GENERATION_MODES.contains(contract.getGenerationMode())) {
            throw new ServiceException(fieldCode + " 的生成方式必须为 EXTRACTED_ONLY 或 EXTRACT_OR_POLISH");
        }
        if (contract.getAliases() == null) contract.setAliases(List.of());
        contract.setAliases(contract.getAliases().stream().filter(StringUtils::isNotBlank)
            .map(String::trim).distinct().toList());
        contract.setRequired(Boolean.TRUE.equals(contract.getRequired()));
        contract.setReadonly(Boolean.TRUE.equals(contract.getReadonly()));
        contract.setHidden(Boolean.TRUE.equals(contract.getHidden()));
    }

    private void validateTool(IndustryFundSkillToolDto tool, Set<String> expectedFields) {
        if (tool == null) throw new ServiceException("Skill工具不能为空");
        requireText(tool.getToolCode(), "Skill工具编码不能为空");
        requireText(tool.getName(), "Skill工具名称不能为空");
        if (!"MCP".equals(tool.getType())) throw new ServiceException("Skill工具类型目前仅支持 MCP");
        requireText(tool.getMcpServerConfigKey(), tool.getToolCode() + " 的 MCP 服务配置键不能为空");
        requireText(tool.getQueryToolName(), tool.getToolCode() + " 的 MCP 查询工具名不能为空");
        requireText(tool.getMatchToolName(), tool.getToolCode() + " 的 MCP 匹配工具名不能为空");
        requireText(tool.getInstructions(), tool.getToolCode() + " 的工具说明不能为空");
        if (tool.getFieldCodes() == null || tool.getFieldCodes().isEmpty()) {
            throw new ServiceException(tool.getToolCode() + " 必须声明适用字段");
        }
        LinkedHashSet<String> fields = new LinkedHashSet<>(tool.getFieldCodes());
        if (fields.size() != tool.getFieldCodes().size()) throw new ServiceException(tool.getToolCode() + " 存在重复字段");
        if (!expectedFields.containsAll(fields)) throw new ServiceException(tool.getToolCode() + " 包含Skill范围外字段");
        tool.setFieldCodes(List.copyOf(fields));
    }

    private void requireText(String value, String message) {
        if (StringUtils.isBlank(value)) throw new ServiceException(message);
    }

    private IndustryFundSkill require(String code) {
        IndustryFundSkill skill = mapper.selectOne(Wrappers.<IndustryFundSkill>lambdaQuery()
            .eq(IndustryFundSkill::getSkillCode, code).last("limit 1"));
        if (skill == null) throw new ServiceException("智能填单Skill不存在");
        return skill;
    }

    private IndustryFundSkill requireFixed(String code) {
        if (!FIXED_SKILLS.contains(code)) throw new ServiceException("不允许修改未知Skill");
        return require(code);
    }

    private void saveVersion(IndustryFundSkill entity, String note) {
        IndustryFundSkillVersion version = new IndustryFundSkillVersion();
        version.setSkillId(entity.getId());
        version.setVersionNo(entity.getVersionNo());
        version.setSnapshotJson(JsonUtils.toJsonString(toVo(entity)));
        version.setChangeNote(note);
        versionMapper.insert(version);
    }

    private IndustryFundSkillVo toVo(IndustryFundSkill entity) {
        IndustryFundSkillVo vo = new IndustryFundSkillVo();
        vo.setId(entity.getId());
        vo.setSkillCode(entity.getSkillCode());
        vo.setTitle(entity.getTitle());
        vo.setSectionKey(entity.getSectionKey());
        vo.setInstructions(entity.getInstructions());
        vo.setFieldCodes(parseStringList(entity.getFieldCodesJson()));
        vo.setFieldContracts(parseFieldContracts(entity.getFieldContractsJson()));
        vo.setTools(parseTools(entity.getToolsJson()));
        vo.setSortOrder(entity.getSortOrder());
        vo.setStatus(entity.getStatus());
        vo.setVersionNo(entity.getVersionNo());
        vo.setUpdateTime(entity.getUpdateTime());
        return vo;
    }

    private List<String> expectedFields(IndustryFundSkill entity) {
        List<String> fields = parseStringList(entity.getFieldCodesJson());
        if (fields.isEmpty()) throw new ServiceException("Skill字段范围为空: " + entity.getSkillCode());
        return fields;
    }

    private List<String> parseStringList(String json) {
        if (StringUtils.isBlank(json)) return List.of();
        List<String> value = JsonUtils.parseObject(json, new TypeReference<List<String>>() { });
        return value == null ? List.of() : value;
    }

    private List<IndustryFundFieldContractDto> parseFieldContracts(String json) {
        if (StringUtils.isBlank(json)) return List.of();
        List<IndustryFundFieldContractDto> value = JsonUtils.parseObject(json,
            new TypeReference<List<IndustryFundFieldContractDto>>() { });
        return value == null ? List.of() : value;
    }

    private List<IndustryFundSkillToolDto> parseTools(String json) {
        if (StringUtils.isBlank(json)) return List.of();
        List<IndustryFundSkillToolDto> value = JsonUtils.parseObject(json,
            new TypeReference<List<IndustryFundSkillToolDto>>() { });
        return value == null ? List.of() : value;
    }

    private IndustryFundSkillVersionVo toVersionVo(IndustryFundSkillVersion entity) {
        IndustryFundSkillVersionVo vo = new IndustryFundSkillVersionVo();
        vo.setId(entity.getId());
        vo.setSkillId(entity.getSkillId());
        vo.setVersionNo(entity.getVersionNo());
        vo.setSnapshot(JsonUtils.parseObject(entity.getSnapshotJson(), Object.class));
        vo.setChangeNote(entity.getChangeNote());
        vo.setCreateTime(entity.getCreateTime());
        return vo;
    }

    private record ContractState(List<String> fieldCodes,
                                 List<IndustryFundFieldContractDto> fieldContracts,
                                 List<IndustryFundSkillToolDto> tools) { }

    public record SkillBundle(Set<String> allowedFields,
                              Map<String, IndustryFundFieldContractDto> fieldContracts,
                              Map<String, IndustryFundSkillToolDto> tools,
                              String prompt,
                              String fieldDefinitionsJson,
                              List<Map<String, Object>> snapshot) { }
}
