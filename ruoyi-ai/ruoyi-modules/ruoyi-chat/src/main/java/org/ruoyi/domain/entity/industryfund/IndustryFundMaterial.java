package org.ruoyi.domain.entity.industryfund;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.ruoyi.common.mybatis.core.domain.BaseEntity;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("industry_fund_material")
public class IndustryFundMaterial extends BaseEntity {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long draftId;
    private Long ossId;
    private Long knowledgeId;
    private Long knowledgeAttachId;
    private String docId;
    private String fileName;
    private String fileType;
    private Long fileSize;
    private String fileHash;
    /** 文件解析后的正文。智能填单直接读取，不再依赖知识库或向量数据库。 */
    private String parsedContent;
    private String parseStatus;
    private Integer parseProgress;
    private String parseError;
}
