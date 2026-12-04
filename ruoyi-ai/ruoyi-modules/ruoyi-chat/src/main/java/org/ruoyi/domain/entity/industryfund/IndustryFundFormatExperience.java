package org.ruoyi.domain.entity.industryfund;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.ruoyi.common.tenant.core.TenantEntity;
import java.util.Date;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("industry_fund_format_experience")
public class IndustryFundFormatExperience extends TenantEntity {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long draftId;
    private Long materialId;
    private Long knowledgeId;
    private Long knowledgeAttachId;
    private String docId;
    private String name;
    private String fileType;
    private String content;
    private String status;
    private Long publishedBy;
    private Date publishedAt;
}
