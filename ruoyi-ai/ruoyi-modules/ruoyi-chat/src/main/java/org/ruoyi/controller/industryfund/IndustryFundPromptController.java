package org.ruoyi.controller.industryfund;

import cn.dev33.satoken.annotation.SaCheckPermission;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.domain.R;
import org.ruoyi.domain.bo.industryfund.IndustryFundPromptDraftBo;
import org.ruoyi.domain.vo.industryfund.IndustryFundPromptVersionVo;
import org.ruoyi.domain.vo.industryfund.IndustryFundPromptVo;
import org.ruoyi.service.industryfund.IndustryFundPromptService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/prompt/industry-fund")
public class IndustryFundPromptController {
    private final IndustryFundPromptService service;

    @SaCheckPermission("prompt:industry-fund:query")
    @GetMapping
    public R<IndustryFundPromptVo> detail() { return R.ok(service.detail()); }

    @SaCheckPermission("prompt:industry-fund:query")
    @GetMapping("/versions")
    public R<List<IndustryFundPromptVersionVo>> versions() { return R.ok(service.versions()); }

    @SaCheckPermission("prompt:industry-fund:edit")
    @PostMapping("/drafts")
    public R<IndustryFundPromptVo> saveDraft(@Valid @RequestBody IndustryFundPromptDraftBo bo) {
        return R.ok(service.saveDraft(bo));
    }

    @SaCheckPermission("prompt:industry-fund:publish")
    @PostMapping("/publish/{versionNo}")
    public R<IndustryFundPromptVo> publish(@PathVariable int versionNo) {
        return R.ok(service.publish(versionNo));
    }

    @SaCheckPermission("prompt:industry-fund:publish")
    @PostMapping("/rollback/{versionNo}")
    public R<IndustryFundPromptVo> rollback(@PathVariable int versionNo) {
        return R.ok(service.rollback(versionNo));
    }
}
