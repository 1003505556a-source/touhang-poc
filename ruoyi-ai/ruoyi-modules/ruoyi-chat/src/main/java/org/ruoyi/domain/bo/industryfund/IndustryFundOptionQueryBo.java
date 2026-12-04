package org.ruoyi.domain.bo.industryfund;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class IndustryFundOptionQueryBo {
    @NotBlank
    private String fieldCode;
    private String keyword;
    private String parentValue;
    private String cursor;
    @Min(1) @Max(500)
    private Integer limit = 100;
    private boolean includeDisabled;
}
