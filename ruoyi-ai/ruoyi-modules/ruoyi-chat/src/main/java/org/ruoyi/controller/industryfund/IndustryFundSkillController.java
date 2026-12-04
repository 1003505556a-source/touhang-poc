package org.ruoyi.controller.industryfund;

import cn.dev33.satoken.annotation.SaCheckPermission;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.domain.R;
import org.ruoyi.domain.bo.industryfund.IndustryFundSkillBo;
import org.ruoyi.domain.vo.industryfund.IndustryFundSkillVersionVo;
import org.ruoyi.domain.vo.industryfund.IndustryFundSkillVo;
import org.ruoyi.service.industryfund.IndustryFundSkillService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/skill/industry-fund")
public class IndustryFundSkillController {
    private final IndustryFundSkillService service;

    @SaCheckPermission("skill:industry-fund:list")
    @GetMapping("/list")
    public R<List<IndustryFundSkillVo>> list() { return R.ok(service.list(false)); }

    @SaCheckPermission("skill:industry-fund:query")
    @GetMapping("/{skillCode}")
    public R<IndustryFundSkillVo> get(@PathVariable String skillCode) { return R.ok(service.get(skillCode)); }

    @SaCheckPermission("skill:industry-fund:edit")
    @PutMapping("/{skillCode}")
    public R<IndustryFundSkillVo> update(@PathVariable String skillCode, @Valid @RequestBody IndustryFundSkillBo bo) {
        return R.ok(service.update(skillCode, bo));
    }

    @SaCheckPermission("skill:industry-fund:query")
    @GetMapping("/{skillCode}/versions")
    public R<List<IndustryFundSkillVersionVo>> versions(@PathVariable String skillCode) {
        return R.ok(service.versions(skillCode));
    }

    @SaCheckPermission("skill:industry-fund:rollback")
    @PostMapping("/{skillCode}/rollback/{versionNo}")
    public R<IndustryFundSkillVo> rollback(@PathVariable String skillCode, @PathVariable int versionNo) {
        return R.ok(service.rollback(skillCode, versionNo));
    }
}
