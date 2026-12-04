package org.ruoyi.domain.vo.financialreport;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/** 财报分析系统 Prompt 视图。 */
@Data
public class FinancialReportPromptVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private String promptId;
    private String promptType;
    private String name;
    private String description;
    private String content;
    private Boolean enabled;
    private String createdAt;
    private String updatedAt;
}
