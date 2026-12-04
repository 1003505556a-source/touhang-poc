package org.ruoyi.domain.bo.industryfund;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

@Data
public class IndustryFundMcpMockRuleBo {
    private Long id;
    @NotBlank
    private String fieldCode;
    @NotBlank
    @Pattern(regexp = "NORMAL|EMPTY|ERROR")
    private String responseMode;
    @Min(0) @Max(10_000)
    private Integer delayMs;
    private String errorCode;
    private String errorMessage;
    private String status;
}
