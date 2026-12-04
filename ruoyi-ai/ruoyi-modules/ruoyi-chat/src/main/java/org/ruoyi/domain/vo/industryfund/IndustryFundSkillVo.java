package org.ruoyi.domain.vo.industryfund;

import lombok.Data;
import org.ruoyi.domain.dto.industryfund.IndustryFundFieldContractDto;
import org.ruoyi.domain.dto.industryfund.IndustryFundSkillToolDto;

import java.util.Date;
import java.util.List;

@Data
public class IndustryFundSkillVo {
    private Long id;
    private String skillCode;
    private String title;
    private String sectionKey;
    private List<String> fieldCodes;
    private List<IndustryFundFieldContractDto> fieldContracts;
    private List<IndustryFundSkillToolDto> tools;
    private String instructions;
    private Integer sortOrder;
    private String status;
    private Integer versionNo;
    private Date updateTime;
}
