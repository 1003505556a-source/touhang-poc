package org.ruoyi.domain.entity.industryfund;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.ruoyi.common.mybatis.core.domain.BaseEntity;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("industry_fund_mcp_mock_rule")
public class IndustryFundMcpMockRule extends BaseEntity {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String fieldCode;
    private String responseMode;
    private Integer delayMs;
    private String errorCode;
    private String errorMessage;
    private String status;
}
