package org.ruoyi.service.industryfund;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.core.utils.StringUtils;
import org.ruoyi.common.json.utils.JsonUtils;
import org.ruoyi.common.mybatis.core.page.PageQuery;
import org.ruoyi.common.mybatis.core.page.TableDataInfo;
import org.ruoyi.common.core.domain.model.LoginUser;
import org.ruoyi.common.satoken.utils.LoginHelper;
import org.ruoyi.domain.bo.industryfund.IndustryFundDraftBo;
import org.ruoyi.domain.entity.industryfund.IndustryFundDraft;
import org.ruoyi.domain.vo.industryfund.IndustryFundDraftVo;
import org.ruoyi.mapper.industryfund.IndustryFundDraftMapper;
import org.ruoyi.mapper.industryfund.IndustryFundMaterialMapper;
import org.ruoyi.mapper.industryfund.IndustryFundRecognitionTaskMapper;
import org.ruoyi.mapper.industryfund.IndustryFundFieldSuggestionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class IndustryFundDraftService {
    public static final String FORM_CODE = "project";
    public static final String FORM_VERSION = "v1";

    private final IndustryFundDraftMapper draftMapper;
    private final IndustryFundMaterialMapper materialMapper;
    private final IndustryFundRecognitionTaskMapper taskMapper;
    private final IndustryFundFieldSuggestionMapper suggestionMapper;

    public TableDataInfo<IndustryFundDraftVo> page(String projectName, String status, PageQuery pageQuery) {
        LambdaQueryWrapper<IndustryFundDraft> wrapper = new LambdaQueryWrapper<IndustryFundDraft>()
            .like(StringUtils.isNotBlank(projectName), IndustryFundDraft::getProjectName, projectName)
            .eq(StringUtils.isNotBlank(status), IndustryFundDraft::getStatus, status)
            .orderByDesc(IndustryFundDraft::getUpdateTime)
            .orderByDesc(IndustryFundDraft::getCreateTime);
        Page<IndustryFundDraft> page = draftMapper.selectPage(pageQuery.build(), wrapper);
        Page<IndustryFundDraftVo> result = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        Map<Long, org.ruoyi.domain.entity.industryfund.IndustryFundRecognitionTask> latestTasks = new LinkedHashMap<>();
        for (org.ruoyi.domain.entity.industryfund.IndustryFundRecognitionTask task : taskMapper.selectList(
            Wrappers.<org.ruoyi.domain.entity.industryfund.IndustryFundRecognitionTask>lambdaQuery()
                .in(!page.getRecords().isEmpty(), org.ruoyi.domain.entity.industryfund.IndustryFundRecognitionTask::getDraftId,
                    page.getRecords().stream().map(IndustryFundDraft::getId).toList())
                .orderByDesc(org.ruoyi.domain.entity.industryfund.IndustryFundRecognitionTask::getCreateTime))) {
            latestTasks.putIfAbsent(task.getDraftId(), task);
        }
        result.setRecords(page.getRecords().stream().map(entity -> {
            IndustryFundDraftVo vo = toVo(entity);
            var task = latestTasks.get(entity.getId());
            if (task != null) {
                vo.setTotalTokens(defaultLong(task.getPromptTokens()) + defaultLong(task.getCompletionTokens()));
                vo.setDurationMs(task.getTotalDurationMs());
            }
            return vo;
        }).toList());
        return TableDataInfo.build(result);
    }

    public IndustryFundDraftVo get(Long id) {
        IndustryFundDraft entity = requireDraft(id);
        return toVo(entity);
    }

    public Long create(IndustryFundDraftBo bo) {
        Date now = new Date();
        IndustryFundDraft entity = new IndustryFundDraft();
        entity.setFormCode(FORM_CODE);
        entity.setFormVersion(FORM_VERSION);
        entity.setProjectName(bo.getProjectName());
        entity.setStatus(StringUtils.defaultIfBlank(bo.getStatus(), "DRAFT"));
        entity.setCreateTime(now);
        entity.setUpdateTime(now);
        entity.setFormDataJson(JsonUtils.toJsonString(withSystemAuditFields(bo.getFormData(), null, now, now)));
        entity.setSourceDetailsJson(JsonUtils.toJsonString(bo.getSourceDetails()));
        entity.setDelFlag("0");
        draftMapper.insert(entity);
        return entity.getId();
    }

    public void update(IndustryFundDraftBo bo) {
        IndustryFundDraft existing = requireDraft(bo.getId());
        Date now = new Date();
        IndustryFundDraft entity = new IndustryFundDraft();
        entity.setId(bo.getId());
        entity.setProjectName(bo.getProjectName());
        entity.setStatus(StringUtils.defaultIfBlank(bo.getStatus(), "DRAFT"));
        entity.setUpdateTime(now);
        entity.setFormDataJson(JsonUtils.toJsonString(withSystemAuditFields(
            bo.getFormData(), existing, existing.getCreateTime(), now)));
        entity.setSourceDetailsJson(JsonUtils.toJsonString(bo.getSourceDetails()));
        draftMapper.updateById(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Collection<Long> ids) {
        for (Long id : ids) {
            IndustryFundDraft draft = requireDraft(id);
            suggestionMapper.delete(Wrappers.<org.ruoyi.domain.entity.industryfund.IndustryFundFieldSuggestion>lambdaQuery()
                .eq(org.ruoyi.domain.entity.industryfund.IndustryFundFieldSuggestion::getDraftId, id));
            taskMapper.delete(Wrappers.<org.ruoyi.domain.entity.industryfund.IndustryFundRecognitionTask>lambdaQuery()
                .eq(org.ruoyi.domain.entity.industryfund.IndustryFundRecognitionTask::getDraftId, id));
            materialMapper.delete(Wrappers.<org.ruoyi.domain.entity.industryfund.IndustryFundMaterial>lambdaQuery()
                .eq(org.ruoyi.domain.entity.industryfund.IndustryFundMaterial::getDraftId, id));
            draftMapper.deleteById(id);
        }
    }

    public Map<String, Object> export(Long id) {
        IndustryFundDraft entity = requireDraft(id);
        Map<String, Object> wrapper = new LinkedHashMap<>();
        wrapper.put("success", true);
        wrapper.put("details", "");
        wrapper.put("code", "0");
        wrapper.put("result", withSystemAuditFields(parseJson(entity.getFormDataJson()), entity,
            entity.getCreateTime(), entity.getUpdateTime()));
        wrapper.put("extras", null);
        wrapper.put("timestamp", System.currentTimeMillis());
        wrapper.put("approveInfo", null);
        wrapper.put("errorMsg", null);
        wrapper.put("errorCode", null);
        return wrapper;
    }

    public IndustryFundDraft requireDraft(Long id) {
        IndustryFundDraft entity = draftMapper.selectById(id);
        if (entity == null) throw new ServiceException("产业基金填单草稿不存在");
        return entity;
    }

    public Set<String> mergeRecognizedValues(Long draftId, Map<String, Object> values) {
        IndustryFundDraft draft = requireDraft(draftId);
        Map<String, Object> formData = StringUtils.isBlank(draft.getFormDataJson())
            ? new LinkedHashMap<>()
            : JsonUtils.parseObject(draft.getFormDataJson(), new TypeReference<LinkedHashMap<String, Object>>() { });
        Set<String> appliedFields = new LinkedHashSet<>();
        values.forEach((fieldCode, value) -> {
            if (!hasFormValue(formData.get(fieldCode))) {
                formData.put(fieldCode, value);
                appliedFields.add(fieldCode);
            }
        });
        if (appliedFields.isEmpty()) return appliedFields;
        IndustryFundDraft update = new IndustryFundDraft();
        update.setId(draftId);
        update.setFormDataJson(JsonUtils.toJsonString(formData));
        update.setStatus("REVIEWING");
        draftMapper.updateById(update);
        return appliedFields;
    }

    private boolean hasFormValue(Object value) {
        if (value == null) return false;
        if (value instanceof CharSequence text) return StringUtils.isNotBlank(text.toString());
        if (value instanceof Collection<?> collection) return !collection.isEmpty();
        if (value instanceof Map<?, ?> map) return !map.isEmpty();
        return true;
    }

    public void updateStatus(Long draftId, String status) {
        IndustryFundDraft update = new IndustryFundDraft();
        update.setId(draftId);
        update.setStatus(status);
        draftMapper.updateById(update);
    }

    private IndustryFundDraftVo toVo(IndustryFundDraft entity) {
        IndustryFundDraftVo vo = new IndustryFundDraftVo();
        vo.setId(entity.getId());
        vo.setFormCode(entity.getFormCode());
        vo.setFormVersion(entity.getFormVersion());
        vo.setProjectName(entity.getProjectName());
        vo.setStatus(entity.getStatus());
        vo.setFormData(withSystemAuditFields(parseJson(entity.getFormDataJson()), entity,
            entity.getCreateTime(), entity.getUpdateTime()));
        vo.setSourceDetails(parseJson(entity.getSourceDetailsJson()));
        vo.setCreateBy(entity.getCreateBy());
        vo.setCreateTime(entity.getCreateTime());
        vo.setUpdateTime(entity.getUpdateTime());
        return vo;
    }

    private Object parseJson(String value) {
        return StringUtils.isBlank(value) ? null : JsonUtils.parseObject(value, Object.class);
    }
    private long defaultLong(Long value) { return value == null ? 0L : value; }

    private Map<String, Object> withSystemAuditFields(Object source, IndustryFundDraft existing,
                                                       Date createTime, Date updateTime) {
        Map<String, Object> formData = source == null
            ? new LinkedHashMap<>()
            : JsonUtils.getObjectMapper().convertValue(source,
                new TypeReference<LinkedHashMap<String, Object>>() { });
        Object creator = existing == null ? null : parseCreator(existing.getFormDataJson());
        if (creator == null || StringUtils.isBlank(creator.toString())) creator = currentUserDisplayName();
        formData.put("operateUserText", creator);
        formData.put("createTime", formatDate(createTime));
        formData.put("updateTime", formatDate(updateTime));
        return formData;
    }

    private Object parseCreator(String formDataJson) {
        if (StringUtils.isBlank(formDataJson)) return null;
        Map<String, Object> stored = JsonUtils.parseObject(formDataJson,
            new TypeReference<LinkedHashMap<String, Object>>() { });
        return stored == null ? null : stored.get("operateUserText");
    }

    private String currentUserDisplayName() {
        LoginUser loginUser = LoginHelper.getLoginUser();
        if (loginUser == null) return "";
        return StringUtils.defaultIfBlank(loginUser.getNickname(), loginUser.getUsername());
    }

    private String formatDate(Date value) {
        return value == null ? "" : new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(value);
    }
}
