package org.ruoyi.domain.entity.industryfund;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.ruoyi.common.mybatis.core.domain.BaseEntity;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("industry_fund_form_draft")
public class IndustryFundDraft extends BaseEntity {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String formCode;
    private String formVersion;
    private String projectName;
    private Long projectKnowledgeId;
    private String status;
    private String formDataJson;
    private String sourceDetailsJson;
    @TableLogic
    private String delFlag;
}
