package org.ruoyi.domain.entity.industryfund;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.ruoyi.common.mybatis.core.domain.BaseEntity;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("industry_fund_skill_version")
public class IndustryFundSkillVersion extends BaseEntity {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long skillId;
    private Integer versionNo;
    private String snapshotJson;
    private String changeNote;
}
