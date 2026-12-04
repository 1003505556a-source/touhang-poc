package org.ruoyi.domain.vo.industryfund;

import lombok.Data;

import java.util.Date;

@Data
public class IndustryFundSkillVersionVo {
    private Long id;
    private Long skillId;
    private Integer versionNo;
    private Object snapshot;
    private String changeNote;
    private Date createTime;
}
