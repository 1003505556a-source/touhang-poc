package org.ruoyi.controller.industryfund;

import cn.dev33.satoken.annotation.SaCheckPermission;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.domain.R;
import org.ruoyi.common.mybatis.core.page.PageQuery;
import org.ruoyi.common.mybatis.core.page.TableDataInfo;
import org.ruoyi.domain.bo.industryfund.IndustryFundDraftBo;
import org.ruoyi.domain.bo.industryfund.IndustryFundMaterialBindBo;
import org.ruoyi.domain.bo.industryfund.IndustryFundSuggestionApplyBo;
import org.ruoyi.domain.bo.industryfund.IndustryFundOptionBo;
import org.ruoyi.domain.bo.industryfund.IndustryFundExperiencePublishBo;
import org.ruoyi.domain.bo.industryfund.IndustryFundOptionQueryBo;
import org.ruoyi.domain.entity.industryfund.IndustryFundFormatExperience;
import org.ruoyi.domain.vo.industryfund.IndustryFundDraftVo;
import org.ruoyi.domain.vo.industryfund.IndustryFundMaterialVo;
import org.ruoyi.domain.vo.industryfund.IndustryFundFieldSuggestionVo;
import org.ruoyi.domain.vo.industryfund.IndustryFundRecognitionTaskVo;
import org.ruoyi.domain.vo.industryfund.IndustryFundOptionVo;
import org.ruoyi.domain.vo.industryfund.IndustryFundOptionQueryVo;
import org.ruoyi.domain.vo.industryfund.IndustryFundOptionTreeNodeVo;
import org.ruoyi.service.industryfund.IndustryFundDraftService;
import org.ruoyi.service.industryfund.IndustryFundMaterialService;
import org.ruoyi.service.industryfund.IndustryFundRecognitionService;
import org.ruoyi.service.industryfund.IndustryFundOptionService;
import org.ruoyi.service.industryfund.IndustryFundOptionMcpGateway;
import org.ruoyi.service.industryfund.IndustryFundSkillToolExecutor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/industry-fund/draft")
public class IndustryFundDraftController {
    private final IndustryFundDraftService draftService;
    private final IndustryFundMaterialService materialService;
    private final IndustryFundRecognitionService recognitionService;
    private final IndustryFundOptionService optionService;
    private final IndustryFundOptionMcpGateway optionMcpGateway;
    private final IndustryFundSkillToolExecutor skillToolExecutor;
    private final org.ruoyi.service.industryfund.IndustryFundFormatExperienceService experienceService;

    @SaCheckPermission("industry:fund:list")
    @GetMapping("/list")
    public TableDataInfo<IndustryFundDraftVo> list(String projectName, String status, PageQuery pageQuery) {
        return draftService.page(projectName, status, pageQuery);
    }

    @SaCheckPermission("industry:fund:query")
    @GetMapping("/{id}")
    public R<IndustryFundDraftVo> get(@NotNull @PathVariable Long id) {
        return R.ok(draftService.get(id));
    }

    @SaCheckPermission("industry:fund:add")
    @PostMapping
    public R<Long> create(@Valid @RequestBody IndustryFundDraftBo bo) {
        return R.ok(draftService.create(bo));
    }

    @SaCheckPermission("industry:fund:edit")
    @PutMapping
    public R<Void> update(@Valid @RequestBody IndustryFundDraftBo bo) {
        draftService.update(bo);
        return R.ok();
    }

    @SaCheckPermission("industry:fund:remove")
    @DeleteMapping("/{ids}")
    public R<Void> delete(@NotEmpty @PathVariable Long[] ids) {
        draftService.delete(List.of(ids));
        return R.ok();
    }

    @SaCheckPermission("industry:fund:export")
    @GetMapping("/{id}/export")
    public R<Map<String, Object>> export(@PathVariable Long id) {
        return R.ok(draftService.export(id));
    }

    @SaCheckPermission("industry:fund:recognize")
    @PostMapping("/{id}/materials")
    public R<List<IndustryFundMaterialVo>> bindMaterials(@PathVariable Long id,
                                                         @Valid @RequestBody IndustryFundMaterialBindBo bo) {
        return R.ok(materialService.bind(id, bo.getOssIds()));
    }

    @SaCheckPermission("industry:fund:query")
    @GetMapping("/{id}/materials")
    public R<List<IndustryFundMaterialVo>> listMaterials(@PathVariable Long id) {
        return R.ok(materialService.list(id));
    }

    @SaCheckPermission("industry:fund:query")
    @GetMapping("/materials/{materialId}/preview")
    public void previewMaterial(@PathVariable Long materialId, HttpServletResponse response) throws IOException {
        materialService.preview(materialId, response);
    }

    @SaCheckPermission("industry:fund:recognize")
    @PostMapping("/materials/{materialId}/reparse")
    public R<Void> reparseMaterial(@PathVariable Long materialId) {
        materialService.reparse(materialId);
        return R.ok();
    }

    @SaCheckPermission("industry:fund:recognize")
    @DeleteMapping("/materials/{materialId}")
    public R<Void> deleteMaterial(@PathVariable Long materialId) {
        materialService.delete(materialId);
        return R.ok();
    }

    @SaCheckPermission("industry:fund:recognize")
    @PostMapping("/{id}/recognition")
    public R<Long> startRecognition(@PathVariable Long id) {
        return R.ok(recognitionService.start(id));
    }

    @SaCheckPermission("industry:fund:query")
    @GetMapping("/{id}/recognition/latest")
    public R<IndustryFundRecognitionTaskVo> latestRecognitionTask(@PathVariable Long id) {
        return R.ok(recognitionService.latestTask(id));
    }

    @SaCheckPermission("industry:fund:query")
    @GetMapping("/recognition/{taskId}")
    public R<IndustryFundRecognitionTaskVo> recognitionTask(@PathVariable Long taskId) {
        return R.ok(recognitionService.getTask(taskId));
    }

    @SaCheckPermission("industry:fund:query")
    @GetMapping(value = "/recognition/{taskId}/events", produces = "text/event-stream")
    public SseEmitter recognitionEvents(@PathVariable Long taskId) {
        return recognitionService.subscribe(taskId);
    }

    @SaCheckPermission("industry:fund:query")
    @GetMapping("/recognition/{taskId}/suggestions")
    public R<List<IndustryFundFieldSuggestionVo>> recognitionSuggestions(@PathVariable Long taskId) {
        return R.ok(recognitionService.suggestions(taskId));
    }

    @SaCheckPermission("industry:fund:recognize")
    @PostMapping("/recognition/{taskId}/cancel")
    public R<Void> cancelRecognition(@PathVariable Long taskId) {
        recognitionService.cancel(taskId);
        return R.ok();
    }

    @SaCheckPermission("industry:fund:edit")
    @PostMapping("/recognition/{taskId}/apply")
    public R<Void> applySuggestions(@PathVariable Long taskId,
                                    @Valid @RequestBody IndustryFundSuggestionApplyBo bo) {
        recognitionService.apply(taskId, bo.getSuggestionIds());
        return R.ok();
    }

    @SaCheckPermission("industry:fund:query")
    @GetMapping("/options/{fieldCode}")
    public R<List<IndustryFundOptionVo>> options(@PathVariable String fieldCode,
                                                 String keyword,
                                                 @RequestParam(defaultValue = "false") boolean includeDisabled) {
        IndustryFundOptionQueryBo bo = new IndustryFundOptionQueryBo();
        bo.setFieldCode(fieldCode); bo.setKeyword(keyword); bo.setIncludeDisabled(includeDisabled); bo.setLimit(500);
        return R.ok(skillToolExecutor.queryOptions(bo).getItems());
    }

    @SaCheckPermission("industry:fund:query")
    @GetMapping("/options/{fieldCode}/tree")
    public R<List<IndustryFundOptionTreeNodeVo>> optionTree(@PathVariable String fieldCode,
                                                             @RequestParam(defaultValue = "false") boolean includeDisabled) {
        return R.ok(optionService.tree(fieldCode, includeDisabled));
    }

    @SaCheckPermission("industry:fund:query")
    @PostMapping("/options/query")
    public R<IndustryFundOptionQueryVo> queryOptions(@Valid @RequestBody IndustryFundOptionQueryBo bo) {
        return R.ok(skillToolExecutor.queryOptions(bo));
    }

    @SaCheckPermission("industry:fund:edit")
    @PostMapping("/options")
    public R<IndustryFundOptionVo> saveOption(@Valid @RequestBody IndustryFundOptionBo bo) {
        IndustryFundOptionVo saved = optionService.save(bo);
        optionMcpGateway.invalidate(saved.getFieldCode());
        return R.ok(saved);
    }

    @SaCheckPermission("industry:fund:edit")
    @DeleteMapping("/options/{optionId}")
    public R<Void> deleteOption(@PathVariable Long optionId) {
        IndustryFundOptionVo existing = optionService.get(optionId);
        optionService.delete(optionId);
        if (existing != null) optionMcpGateway.invalidate(existing.getFieldCode());
        return R.ok();
    }

    @SaCheckPermission("industry:fund:edit")
    @PostMapping("/options/reset-seed")
    public R<Integer> resetOptions() {
        int count = optionService.resetSeed();
        optionMcpGateway.invalidateAll();
        return R.ok(count);
    }

    @SaCheckPermission("industry:fund:query")
    @GetMapping("/config/status")
    public R<Map<String, Object>> configStatus() {
        return R.ok(recognitionService.configStatus());
    }

    @SaCheckPermission("industry:fund:query")
    @GetMapping("/knowledge/status")
    public R<Map<String, Object>> knowledgeStatus() {
        return R.ok(Map.of("initialized", false, "knowledgeId", "", "publishedExperienceCount", 0,
            "mode", "DIRECT_DOCUMENT", "message", "智能填单已使用材料直读模式，不再使用知识库"));
    }

    @SaCheckPermission("industry:fund:edit")
    @PostMapping("/{id}/format-experience/preview")
    public R<Map<String, Object>> previewExperience(@PathVariable Long id, @RequestParam Long materialId) {
        return R.ok(experienceService.preview(id, materialId));
    }

    @SaCheckPermission("industry:fund:experience:publish")
    @PostMapping("/{id}/format-experience/publish")
    public R<Long> publishExperience(@PathVariable Long id, @Valid @RequestBody IndustryFundExperiencePublishBo bo) {
        return R.ok(experienceService.publish(id, bo));
    }

    @SaCheckPermission("industry:fund:query")
    @GetMapping("/format-experience/list")
    public R<List<IndustryFundFormatExperience>> experienceList(String status) {
        return R.ok(experienceService.list(status));
    }

    @SaCheckPermission("industry:fund:experience:publish")
    @PutMapping("/format-experience/{experienceId}/status")
    public R<Void> experienceStatus(@PathVariable Long experienceId, @RequestParam String status) {
        experienceService.updateStatus(experienceId, status); return R.ok();
    }

    @SaCheckPermission("industry:fund:experience:remove")
    @DeleteMapping("/format-experience/{experienceId}")
    public R<Void> removeExperience(@PathVariable Long experienceId) {
        experienceService.delete(experienceId); return R.ok();
    }
}
