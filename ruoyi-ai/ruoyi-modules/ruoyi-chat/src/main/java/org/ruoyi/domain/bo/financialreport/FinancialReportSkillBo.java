package org.ruoyi.domain.bo.financialreport;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 财报分析维度 Skill 新增/修改参数。
 */
@Data
public class FinancialReportSkillBo {

    @NotBlank(message = "Skill 编码不能为空")
    @Pattern(
        regexp = "financial-report-[a-z0-9]+(?:-[a-z0-9]+)*",
        message = "Skill 编码必须以 financial-report- 开头，并且只能包含小写字母、数字和连字符"
    )
    private String skillName;

    @NotBlank(message = "Skill 名称不能为空")
    @Size(max = 100, message = "Skill 名称不能超过 100 个字符")
    private String title;

    @NotNull(message = "排序不能为空")
    @Min(value = 1, message = "排序不能小于 1")
    @Max(value = 100, message = "排序不能大于 100")
    private Integer order;

    @NotBlank(message = "分析目标不能为空")
    @Size(max = 2000, message = "分析目标不能超过 2000 个字符")
    private String purpose;

    @NotEmpty(message = "至少需要一个证据页关键词")
    @Size(max = 100, message = "证据页关键词不能超过 100 个")
    private List<@NotBlank(message = "证据页关键词不能为空") String> pageKeywords;

    @NotBlank(message = "Skill 执行说明不能为空")
    @Size(max = 200_000, message = "Skill 执行说明过长")
    private String instructions;

    /** 保留每个维度不同的公式、指标、风险规则等完整结构化配置。 */
    @NotNull(message = "Skill 结构化配置不能为空")
    private Map<String, Object> config;
}
