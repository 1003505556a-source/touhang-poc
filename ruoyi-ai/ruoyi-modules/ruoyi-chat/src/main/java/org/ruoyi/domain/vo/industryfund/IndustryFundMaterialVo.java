package org.ruoyi.domain.vo.industryfund;

import lombok.Data;

import java.util.Date;

@Data
public class IndustryFundMaterialVo {
    private Long id;
    private Long draftId;
    private Long ossId;
    private Long knowledgeId;
    private Long knowledgeAttachId;
    private String docId;
    private String fileName;
    private String fileType;
    private Long fileSize;
    private String parseStatus;
    private Integer parseProgress;
    private String parseError;
    private Date createTime;
}
