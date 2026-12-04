package org.ruoyi.domain.vo.industryfund;

import lombok.Data;

import java.util.Date;

@Data
public class IndustryFundDraftVo {
    private Long id;
    private String formCode;
    private String formVersion;
    private String projectName;
    private String status;
    private Object formData;
    private Object sourceDetails;
    private Long createBy;
    private Date createTime;
    private Date updateTime;
    private Long totalTokens;
    private Long durationMs;
}
