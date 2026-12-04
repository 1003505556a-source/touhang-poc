package org.ruoyi.domain.bo.industryfund;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;
import org.ruoyi.domain.dto.industryfund.IndustryFundFieldContractDto;
import org.ruoyi.domain.dto.industryfund.IndustryFundSkillToolDto;

import java.util.List;

@Data
public class IndustryFundSkillBo {
    @NotBlank
    private String title;
    @NotBlank
    @Size(max = 50_000)
    private String instructions;
    @Min(1) @Max(1000)
    private Integer sortOrder;
    private String status;
    @Size(max = 500)
    private String changeNote;
    private List<IndustryFundFieldContractDto> fieldContracts;
    private List<IndustryFundSkillToolDto> tools;
}
