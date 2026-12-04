package org.ruoyi.domain.entity.industryfund;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.ruoyi.common.tenant.core.TenantEntity;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("industry_fund_shared_knowledge")
public class IndustryFundSharedKnowledge extends TenantEntity {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long knowledgeId;
}
