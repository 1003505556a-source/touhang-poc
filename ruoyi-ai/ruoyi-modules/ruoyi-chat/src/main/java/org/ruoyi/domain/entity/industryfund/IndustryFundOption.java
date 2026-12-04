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
@TableName("industry_fund_option")
public class IndustryFundOption extends BaseEntity {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String fieldCode;
    private String optionValue;
    private String optionLabel;
    private String aliases;
    private String parentValue;
    private Integer sortOrder;
    private String status;
    @TableLogic
    private String delFlag;
}
