package org.ruoyi.service.industryfund;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import cn.hutool.core.util.RandomUtil;
import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.json.utils.JsonUtils;
import org.ruoyi.common.satoken.utils.LoginHelper;
import org.ruoyi.domain.bo.industryfund.IndustryFundExperiencePublishBo;
import org.ruoyi.domain.entity.industryfund.*;
import org.ruoyi.mapper.industryfund.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@RequiredArgsConstructor
public class IndustryFundFormatExperienceService {
    private final IndustryFundFormatExperienceMapper mapper;
    private final IndustryFundMaterialMapper materialMapper;
    private final IndustryFundFieldSuggestionMapper suggestionMapper;
    private final IndustryFundDraftService draftService;

    public Map<String, Object> preview(Long draftId, Long materialId) {
        IndustryFundDraft draft = draftService.requireDraft(draftId);
        IndustryFundMaterial material = materialMapper.selectOne(Wrappers.<IndustryFundMaterial>lambdaQuery()
            .eq(IndustryFundMaterial::getId, materialId).eq(IndustryFundMaterial::getDraftId, draftId).last("limit 1"));
        if (material == null || !"COMPLETED".equals(material.getParseStatus())) throw new ServiceException("请选择已解析完成的当前填单材料");
        List<IndustryFundFieldSuggestion> matched = suggestionMapper.selectList(Wrappers.<IndustryFundFieldSuggestion>lambdaQuery()
            .eq(IndustryFundFieldSuggestion::getDraftId, draftId)
            .and(wrapper -> wrapper.eq(IndustryFundFieldSuggestion::getStatus, "ACCEPTED")
                .or().ge(IndustryFundFieldSuggestion::getConfidence, 1D))).stream()
            .filter(item -> hasEvidenceFromMaterial(item, material))
            .toList();
        if (matched.isEmpty()) {
            throw new ServiceException("当前文件没有可沉淀的已确认字段，请确认识别证据来自该文件");
        }
        StringBuilder content = new StringBuilder("# 产业基金文档版式经验\n\n")
            .append("版式范围：单份来源文件，可覆盖多个业务主题和表单区块。\n")
            .append("解析格式：").append(material.getFileType()).append("（仅用于选择解析方式，不作为模板分类）\n")
            .append("用途：仅用于识别版式、字段别名和位置，不得作为业务值来源。\n\n## 本文件字段映射\n");
        matched.stream().sorted(Comparator.comparing(IndustryFundFieldSuggestion::getFieldCode)).forEach(item -> {
            String sourceExpression = item.getSourceExpression();
            if (sourceExpression == null || sourceExpression.isBlank()) sourceExpression = "未提取原文命名";
            content.append("- 原文命名「").append(sourceExpression).append("」 -> ")
                .append(item.getFieldCode()).append("：<").append(item.getFieldCode()).append("值>\n");
        });
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("materialId", materialId);
        result.put("name", "文档版式识别经验-" + material.getId());
        result.put("content", content.toString());
        result.put("fieldCount", matched.size());
        result.put("safe", true);
        return result;
    }

    private boolean hasEvidenceFromMaterial(IndustryFundFieldSuggestion suggestion, IndustryFundMaterial material) {
        if (material.getDocId() == null || suggestion.getEvidenceJson() == null) return false;
        JsonNode evidence = JsonUtils.getObjectMapper().valueToTree(
            JsonUtils.parseObject(suggestion.getEvidenceJson(), Object.class));
        if (!evidence.isArray()) return false;
        for (JsonNode item : evidence) {
            if (material.getDocId().equals(item.path("docId").asText())) return true;
        }
        return false;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long publish(Long draftId, IndustryFundExperiencePublishBo bo) {
        draftService.requireDraft(draftId);
        IndustryFundMaterial material = materialMapper.selectOne(Wrappers.<IndustryFundMaterial>lambdaQuery()
            .eq(IndustryFundMaterial::getId, bo.getMaterialId()).eq(IndustryFundMaterial::getDraftId, draftId).last("limit 1"));
        if (material == null) throw new ServiceException("来源材料不存在");
        assertDesensitized(bo.getContent());
        IndustryFundFormatExperience entity = new IndustryFundFormatExperience();
        entity.setDraftId(draftId); entity.setMaterialId(material.getId());
        entity.setDocId("format-" + RandomUtil.randomString(10)); entity.setName(bo.getName());
        entity.setFileType(material.getFileType()); entity.setContent(bo.getContent()); entity.setStatus("PUBLISHED");
        entity.setPublishedBy(LoginHelper.getUserId()); entity.setPublishedAt(new Date());
        mapper.insert(entity);
        return entity.getId();
    }

    public List<IndustryFundFormatExperience> list(String status) {
        return mapper.selectList(Wrappers.<IndustryFundFormatExperience>lambdaQuery()
            .eq(status != null && !status.isBlank(), IndustryFundFormatExperience::getStatus, status)
            .orderByDesc(IndustryFundFormatExperience::getCreateTime));
    }

    public List<String> publishedDocIds(Long knowledgeId) {
        return mapper.selectList(Wrappers.<IndustryFundFormatExperience>lambdaQuery()
            .eq(IndustryFundFormatExperience::getKnowledgeId, knowledgeId)
            .eq(IndustryFundFormatExperience::getStatus, "PUBLISHED")).stream()
            .map(IndustryFundFormatExperience::getDocId).filter(Objects::nonNull).distinct().toList();
    }

    public void updateStatus(Long id, String status) {
        if (!List.of("PUBLISHED", "DISABLED").contains(status)) throw new ServiceException("不支持的状态");
        IndustryFundFormatExperience entity = require(id); entity.setStatus(status); mapper.updateById(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        mapper.deleteById(require(id).getId());
    }

    private IndustryFundFormatExperience require(Long id) {
        IndustryFundFormatExperience entity = mapper.selectById(id);
        if (entity == null) throw new ServiceException("格式经验不存在"); return entity;
    }

    private void assertDesensitized(String content) {
        if (content.matches("(?s).*\\b\\d{18}\\b.*") || content.matches("(?s).*1[3-9]\\d{9}.*")
            || content.matches("(?s).*[\\u4e00-\\u9fa5]{2,}(?:有限公司|股份有限公司).*")
            || content.matches("(?s).*\\d{4}[-/年]\\d{1,2}[-/月]\\d{1,2}.*")
            || content.matches("(?s).*\\d[\\d,.]*\\s*(?:万元|亿元|元|万|亿).*")) {
            throw new ServiceException("脱敏校验未通过：内容中仍可能包含企业名称、信用代码、手机号、日期或金额");
        }
    }
}
