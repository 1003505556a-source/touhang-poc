package org.ruoyi.controller.financialreport;

import cn.dev33.satoken.annotation.SaCheckPermission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.domain.R;
import org.ruoyi.domain.bo.financialreport.FinancialReportPromptBo;
import org.ruoyi.domain.vo.financialreport.FinancialReportPromptVo;
import org.ruoyi.service.financialreport.FinancialReportPromptService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 后台 Prompt 管理——财报分析 Prompt 管理。 */
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/prompt/financial-report")
public class FinancialReportPromptController {

    private static final String PROMPT_ID_PATTERN = "[a-z0-9]+(?:-[a-z0-9]+)*";

    private final FinancialReportPromptService promptService;

    @SaCheckPermission("prompt:financial-report:list")
    @GetMapping("/list")
    public R<List<FinancialReportPromptVo>> list() {
        return R.ok(promptService.list());
    }

    @SaCheckPermission("prompt:financial-report:query")
    @GetMapping("/{promptId}")
    public R<FinancialReportPromptVo> get(
        @Pattern(regexp = PROMPT_ID_PATTERN, message = "Prompt 编码格式不正确")
        @PathVariable String promptId
    ) {
        return R.ok(promptService.get(promptId));
    }

    @SaCheckPermission("prompt:financial-report:edit")
    @PutMapping("/{promptId}")
    public R<FinancialReportPromptVo> edit(
        @Pattern(regexp = PROMPT_ID_PATTERN, message = "Prompt 编码格式不正确")
        @PathVariable String promptId,
        @Valid @RequestBody FinancialReportPromptBo bo
    ) {
        return R.ok(promptService.update(promptId, bo));
    }
}
