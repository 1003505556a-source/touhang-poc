package org.ruoyi.domain.vo.industryfund;

import lombok.Data;

import java.util.Date;
import java.util.List;

@Data
public class IndustryFundPromptVersionVo {
    private Long id;
    private Integer version;
    private String content;
    private List<String> variables;
    private String changeLog;
    private String status;
    private String checksum;
    private Date publishTime;
    private Date createTime;
}
