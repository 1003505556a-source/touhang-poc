package org.ruoyi.domain.bo.financialreport;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 财报分析系统 Prompt 新增/修改参数。 */
@Data
public class FinancialReportPromptBo {

    @NotBlank(message = "Prompt 编码不能为空")
    @Pattern(
        regexp = "[a-z0-9]+(?:-[a-z0-9]+)*",
        message = "Prompt 编码只能包含小写字母、数字和连字符"
    )
    private String promptId;

    @Pattern(
        regexp = "ANALYSIS|INTENT_ROUTER",
        message = "Prompt 类型只能是 ANALYSIS 或 INTENT_ROUTER"
    )
    private String promptType = "ANALYSIS";

    @NotBlank(message = "Prompt 名称不能为空")
    @Size(max = 200, message = "Prompt 名称不能超过 200 个字符")
    private String name;

    @Size(max = 2000, message = "Prompt 描述不能超过 2000 个字符")
    private String description;

    @NotBlank(message = "Prompt 内容不能为空")
    @Size(max = 500_000, message = "Prompt 内容过长")
    private String content;

    @NotNull(message = "启用状态不能为空")
    private Boolean enabled;

}
