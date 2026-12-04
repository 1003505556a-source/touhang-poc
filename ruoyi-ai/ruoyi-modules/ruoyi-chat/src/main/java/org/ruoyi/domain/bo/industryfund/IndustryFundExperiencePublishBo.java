package org.ruoyi.domain.bo.industryfund;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class IndustryFundExperiencePublishBo {
    @NotNull private Long materialId;
    @NotBlank private String name;
    @NotBlank private String content;
}
