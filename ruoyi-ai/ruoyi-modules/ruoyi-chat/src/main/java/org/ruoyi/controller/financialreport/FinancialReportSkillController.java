package org.ruoyi.controller.financialreport;

import cn.dev33.satoken.annotation.SaCheckPermission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.domain.R;
import org.ruoyi.domain.bo.financialreport.FinancialReportSkillBo;
import org.ruoyi.domain.vo.financialreport.FinancialReportSkillVo;
import org.ruoyi.service.financialreport.FinancialReportSkillService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 后台 Skill 管理——财报分析 Skill 管理。
 */
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/skill/financial-report")
public class FinancialReportSkillController {

    private static final String SKILL_NAME_PATTERN = "financial-report-[a-z0-9]+(?:-[a-z0-9]+)*";

    private final FinancialReportSkillService skillService;

    @SaCheckPermission("skill:financial-report:list")
    @GetMapping("/list")
    public R<List<FinancialReportSkillVo>> list() {
        return R.ok(skillService.list());
    }

    @SaCheckPermission("skill:financial-report:query")
    @GetMapping("/{skillName}")
    public R<FinancialReportSkillVo> get(
        @Pattern(regexp = SKILL_NAME_PATTERN, message = "Skill 编码格式不正确")
        @PathVariable String skillName
    ) {
        return R.ok(skillService.get(skillName));
    }

    @SaCheckPermission("skill:financial-report:add")
    @PostMapping
    public R<FinancialReportSkillVo> add(@Valid @RequestBody FinancialReportSkillBo bo) {
        return R.ok(skillService.create(bo));
    }

    @SaCheckPermission("skill:financial-report:edit")
    @PutMapping("/{skillName}")
    public R<FinancialReportSkillVo> edit(
        @Pattern(regexp = SKILL_NAME_PATTERN, message = "Skill 编码格式不正确")
        @PathVariable String skillName,
        @Valid @RequestBody FinancialReportSkillBo bo
    ) {
        return R.ok(skillService.update(skillName, bo));
    }

    @SaCheckPermission("skill:financial-report:remove")
    @DeleteMapping("/{skillName}")
    public R<Void> delete(
        @Pattern(regexp = SKILL_NAME_PATTERN, message = "Skill 编码格式不正确")
        @PathVariable String skillName
    ) {
        skillService.delete(skillName);
        return R.ok();
    }
}
