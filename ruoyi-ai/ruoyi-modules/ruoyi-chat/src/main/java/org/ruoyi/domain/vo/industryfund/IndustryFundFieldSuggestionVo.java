package org.ruoyi.domain.vo.industryfund;

import lombok.Data;

@Data
public class IndustryFundFieldSuggestionVo {
    private Long id;
    private Long taskId;
    private Long draftId;
    private String fieldCode;
    private String sourceExpression;
    private Object currentValue;
    private Object suggestedValue;
    private String displayValue;
    private Double confidence;
    private String confidenceLevel;
    private String status;
    private String reasoningSummary;
    private Object evidence;
    private String validationMessage;
}
