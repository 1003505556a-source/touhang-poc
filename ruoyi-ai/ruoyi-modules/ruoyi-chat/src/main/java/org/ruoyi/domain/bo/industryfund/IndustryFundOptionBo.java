package org.ruoyi.domain.bo.industryfund;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class IndustryFundOptionBo {
    private Long id;
    @NotBlank private String fieldCode;
    @NotBlank private String optionValue;
    @NotBlank private String optionLabel;
    private String aliases;
    private String parentValue;
    private Integer sortOrder;
    private String status;
}
