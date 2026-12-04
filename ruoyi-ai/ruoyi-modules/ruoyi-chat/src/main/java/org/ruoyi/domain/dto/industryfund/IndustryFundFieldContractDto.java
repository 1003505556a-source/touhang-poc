package org.ruoyi.domain.dto.industryfund;

import lombok.Data;

import java.util.List;

/**
 * 智能填单 Skill 的单字段完整契约。
 */
@Data
public class IndustryFundFieldContractDto {
    private String fieldCode;
    private String label;
    private String type;
    private Boolean required;
    private Boolean readonly;
    private Boolean hidden;
    private String unit;
    private List<String> aliases;
    private String description;
    private String extractionRule;
    private String evidenceRule;
    private String valueRule;
    private String generationMode;
    private String toolCode;
}
