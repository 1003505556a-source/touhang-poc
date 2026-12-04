package org.ruoyi.service.industryfund;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.core.utils.StringUtils;
import org.ruoyi.common.json.utils.JsonUtils;
import org.ruoyi.domain.bo.industryfund.IndustryFundPromptDraftBo;
import org.ruoyi.domain.entity.prompt.AiPrompt;
import org.ruoyi.domain.entity.prompt.AiPromptVersion;
import org.ruoyi.domain.vo.industryfund.IndustryFundPromptVersionVo;
import org.ruoyi.domain.vo.industryfund.IndustryFundPromptVo;
import org.ruoyi.mapper.prompt.AiPromptMapper;
import org.ruoyi.mapper.prompt.AiPromptVersionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class IndustryFundPromptService {
    public static final String PROMPT_KEY = "industry-fund-extraction";
    private static final Pattern VARIABLE_PATTERN = Pattern.compile("\\{\\{\\s*([a-zA-Z][a-zA-Z0-9]*)\\s*\\}\\}");
    private static final List<String> AVAILABLE_VARIABLES = List.of(
        "agentSystemPrompt", "skillPrompt", "fieldDefinitions", "currentDraft",
        "formatGuidance", "documentEvidence");
    /**
     * 运行变量全部为可选项：模板可以不声明占位符，运行时也允许没有对应值。
     * 模板保留占位符时仍会注入实际值；没有运行值时按空文本处理。
     */
    private static final Set<String> REQUIRED_TEMPLATE_VARIABLES = Set.of();
    private static final Set<String> REQUIRED_RUNTIME_VARIABLES = Set.of();

    private final AiPromptMapper promptMapper;
    private final AiPromptVersionMapper versionMapper;

    public IndustryFundPromptVo detail() {
        AiPrompt prompt = requirePrompt();
        AiPromptVersion latest = findVersion(prompt.getId(), prompt.getLatestVersion());
        return toVo(prompt, latest);
    }

    public List<IndustryFundPromptVersionVo> versions() {
        AiPrompt prompt = requirePrompt();
        return versionMapper.selectList(Wrappers.<AiPromptVersion>lambdaQuery()
                .eq(AiPromptVersion::getPromptId, prompt.getId())
                .orderByDesc(AiPromptVersion::getVersion))
            .stream().map(this::toVersionVo).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public IndustryFundPromptVo saveDraft(IndustryFundPromptDraftBo bo) {
        AiPrompt prompt = requirePrompt();
        List<String> variables = validateTemplate(bo.getContent());
        int versionNo = (prompt.getLatestVersion() == null ? 0 : prompt.getLatestVersion()) + 1;
        AiPromptVersion version = new AiPromptVersion();
        version.setPromptId(prompt.getId());
        version.setVersion(versionNo);
        version.setContent(bo.getContent());
        version.setVariablesJson(JsonUtils.toJsonString(variables));
        version.setChangeLog(bo.getChangeLog());
        version.setStatus("DRAFT");
        version.setChecksum(checksum(bo.getContent()));
        versionMapper.insert(version);
        prompt.setLatestVersion(versionNo);
        promptMapper.updateById(prompt);
        return toVo(prompt, version);
    }

    @Transactional(rollbackFor = Exception.class)
    public IndustryFundPromptVo publish(int versionNo) {
        AiPrompt prompt = requirePrompt();
        AiPromptVersion selected = requireVersion(prompt.getId(), versionNo);
        if (Objects.equals(prompt.getActiveVersion(), versionNo) && "PUBLISHED".equals(selected.getStatus())) {
            return toVo(prompt, selected);
        }
        if (!"DRAFT".equals(selected.getStatus())) {
            throw new ServiceException("仅草稿版本可以发布；如需恢复历史版本，请使用回退功能");
        }
        validateTemplate(selected.getContent());
        archivePublished(prompt.getId());
        selected.setStatus("PUBLISHED");
        selected.setPublishTime(new Date());
        versionMapper.updateById(selected);
        prompt.setStatus("PUBLISHED");
        prompt.setActiveVersion(versionNo);
        promptMapper.updateById(prompt);
        return toVo(prompt, selected);
    }

    @Transactional(rollbackFor = Exception.class)
    public IndustryFundPromptVo rollback(int sourceVersionNo) {
        AiPrompt prompt = requirePrompt();
        AiPromptVersion source = requireVersion(prompt.getId(), sourceVersionNo);
        IndustryFundPromptDraftBo draft = new IndustryFundPromptDraftBo();
        draft.setContent(source.getContent());
        draft.setChangeLog("回退自版本 " + sourceVersionNo);
        IndustryFundPromptVo created = saveDraft(draft);
        return publish(created.getLatestVersion());
    }

    public RenderedPrompt renderActive(Map<String, String> variables) {
        AiPrompt prompt = requirePrompt();
        if (!"PUBLISHED".equals(prompt.getStatus()) || prompt.getActiveVersion() == null) {
            throw new ServiceException("智能填单 Prompt 尚未发布，请先在 Prompt 管理中发布版本");
        }
        AiPromptVersion active = requireVersion(prompt.getId(), prompt.getActiveVersion());
        if (!"PUBLISHED".equals(active.getStatus())) {
            throw new ServiceException("智能填单 Prompt 当前激活版本不是已发布状态，请重新发布有效版本");
        }
        validateTemplate(active.getContent());
        String rendered = active.getContent();
        for (String name : AVAILABLE_VARIABLES) {
            if (REQUIRED_RUNTIME_VARIABLES.contains(name) && !variables.containsKey(name)) {
                throw new ServiceException("智能填单 Prompt 缺少运行变量: " + name);
            }
            rendered = rendered.replace("{{" + name + "}}", StringUtils.defaultString(variables.get(name)));
            rendered = rendered.replaceAll("\\{\\{\\s*" + Pattern.quote(name) + "\\s*\\}\\}",
                Matcher.quoteReplacement(StringUtils.defaultString(variables.get(name))));
        }
        Matcher unresolved = VARIABLE_PATTERN.matcher(rendered);
        if (unresolved.find()) throw new ServiceException("智能填单 Prompt 存在未解析变量: " + unresolved.group(1));
        return new RenderedPrompt(rendered, prompt.getPromptKey(), active.getVersion(), active.getChecksum());
    }

    private AiPrompt requirePrompt() {
        AiPrompt prompt = promptMapper.selectOne(Wrappers.<AiPrompt>lambdaQuery()
            .eq(AiPrompt::getPromptKey, PROMPT_KEY).last("limit 1"));
        if (prompt == null) {
            throw new ServiceException("未配置智能填单 Prompt，请执行数据库升级脚本并在 Prompt 管理中发布版本");
        }
        return prompt;
    }

    private AiPromptVersion findVersion(Long promptId, Integer versionNo) {
        return versionNo == null ? null : versionMapper.selectOne(Wrappers.<AiPromptVersion>lambdaQuery()
            .eq(AiPromptVersion::getPromptId, promptId).eq(AiPromptVersion::getVersion, versionNo).last("limit 1"));
    }

    private AiPromptVersion requireVersion(Long promptId, Integer versionNo) {
        AiPromptVersion version = findVersion(promptId, versionNo);
        if (version == null) throw new ServiceException("智能填单 Prompt 版本不存在: " + versionNo);
        return version;
    }

    private void archivePublished(Long promptId) {
        List<AiPromptVersion> published = versionMapper.selectList(Wrappers.<AiPromptVersion>lambdaQuery()
            .eq(AiPromptVersion::getPromptId, promptId).eq(AiPromptVersion::getStatus, "PUBLISHED"));
        for (AiPromptVersion version : published) {
            version.setStatus("ARCHIVED");
            versionMapper.updateById(version);
        }
    }

    private List<String> validateTemplate(String content) {
        if (StringUtils.isBlank(content)) throw new ServiceException("智能填单 Prompt 内容不能为空");
        LinkedHashSet<String> variables = new LinkedHashSet<>();
        Matcher matcher = VARIABLE_PATTERN.matcher(content);
        while (matcher.find()) variables.add(matcher.group(1));
        Set<String> unknown = new LinkedHashSet<>(variables);
        unknown.removeAll(AVAILABLE_VARIABLES);
        if (!unknown.isEmpty()) throw new ServiceException("智能填单 Prompt 包含未知变量: " + String.join(", ", unknown));
        Set<String> missing = new LinkedHashSet<>(REQUIRED_TEMPLATE_VARIABLES);
        missing.removeAll(variables);
        if (!missing.isEmpty()) throw new ServiceException("智能填单 Prompt 必须包含变量: " + String.join(", ", missing));
        return List.copyOf(variables);
    }

    private String checksum(String content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new ServiceException("计算 Prompt 校验值失败", error);
        }
    }

    private IndustryFundPromptVo toVo(AiPrompt prompt, AiPromptVersion version) {
        IndustryFundPromptVo vo = new IndustryFundPromptVo();
        vo.setPromptKey(prompt.getPromptKey());
        vo.setDisplayName(prompt.getDisplayName());
        vo.setDescription(prompt.getDescription());
        vo.setStatus(prompt.getStatus());
        vo.setActiveVersion(prompt.getActiveVersion());
        vo.setLatestVersion(prompt.getLatestVersion());
        vo.setContent(version == null ? "" : version.getContent());
        vo.setVersionStatus(version == null ? null : version.getStatus());
        vo.setAvailableVariables(AVAILABLE_VARIABLES);
        vo.setRequiredVariables(List.copyOf(REQUIRED_TEMPLATE_VARIABLES));
        return vo;
    }

    private IndustryFundPromptVersionVo toVersionVo(AiPromptVersion entity) {
        IndustryFundPromptVersionVo vo = new IndustryFundPromptVersionVo();
        vo.setId(entity.getId());
        vo.setVersion(entity.getVersion());
        vo.setContent(entity.getContent());
        List<String> variables = JsonUtils.parseObject(entity.getVariablesJson(), new TypeReference<List<String>>() { });
        vo.setVariables(variables == null ? List.of() : variables);
        vo.setChangeLog(entity.getChangeLog());
        vo.setStatus(entity.getStatus());
        vo.setChecksum(entity.getChecksum());
        vo.setPublishTime(entity.getPublishTime());
        vo.setCreateTime(entity.getCreateTime());
        return vo;
    }

    public record RenderedPrompt(String content, String promptKey, Integer version, String checksum) { }
}
