package org.ruoyi.domain.vo.industryfund;

import lombok.Data;

import java.util.List;

@Data
public class IndustryFundPromptVo {
    private String promptKey;
    private String displayName;
    private String description;
    private String status;
    private Integer activeVersion;
    private Integer latestVersion;
    private String content;
    private String versionStatus;
    private List<String> availableVariables;
    private List<String> requiredVariables;
}
