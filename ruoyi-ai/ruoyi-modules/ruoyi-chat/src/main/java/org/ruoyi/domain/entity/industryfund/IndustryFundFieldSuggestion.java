package org.ruoyi.domain.entity.industryfund;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.ruoyi.common.mybatis.core.domain.BaseEntity;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("industry_fund_field_suggestion")
public class IndustryFundFieldSuggestion extends BaseEntity {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long taskId;
    private Long draftId;
    private String fieldCode;
    private String sourceExpression;
    private String currentValueJson;
    private String suggestedValueJson;
    private String displayValue;
    private Double confidence;
    private String confidenceLevel;
    private String status;
    private String reasoningSummary;
    private String evidenceJson;
    private String validationMessage;
}
