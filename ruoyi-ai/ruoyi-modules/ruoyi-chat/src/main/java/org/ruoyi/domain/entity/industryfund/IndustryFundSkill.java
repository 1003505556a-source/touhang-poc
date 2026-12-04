package org.ruoyi.domain.entity.industryfund;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.ruoyi.common.mybatis.core.domain.BaseEntity;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("industry_fund_skill")
public class IndustryFundSkill extends BaseEntity {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String skillCode;
    private String title;
    private String sectionKey;
    private String fieldCodesJson;
    private String fieldContractsJson;
    private String toolsJson;
    private String instructions;
    private Integer sortOrder;
    private String status;
    private Integer versionNo;
}
