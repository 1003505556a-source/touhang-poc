package org.ruoyi.workflow.workflow.node.industryfund;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;

@Data
public class IndustryFundRecognitionNodeConfig {
    @Min(30) @Max(1800)
    @JsonProperty("timeout_seconds")
    private Integer timeoutSeconds = 600;
}
