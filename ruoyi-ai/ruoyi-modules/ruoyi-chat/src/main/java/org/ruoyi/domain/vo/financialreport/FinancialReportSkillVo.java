package org.ruoyi.domain.vo.financialreport;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * 财报分析维度 Skill 视图。
 */
@Data
public class FinancialReportSkillVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private String skillName;
    private String title;
    private Integer order;
    private String purpose;
    private List<String> pageKeywords;
    private String instructions;
    private Map<String, Object> config;
    /** 是否为需求规定的 7 个核心 Skill。 */
    private Boolean core;
    /** 核心 Skill 为 false，自选 Skill 为 true。 */
    private Boolean deletable;
}
