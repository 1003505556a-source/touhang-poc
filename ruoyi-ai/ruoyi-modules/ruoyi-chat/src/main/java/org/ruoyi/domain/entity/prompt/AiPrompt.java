package org.ruoyi.domain.entity.prompt;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.ruoyi.common.mybatis.core.domain.BaseEntity;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ai_prompt")
public class AiPrompt extends BaseEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String promptKey;
    private String displayName;
    private String category;
    private String description;
    private String status;
    private Integer activeVersion;
    private Integer latestVersion;
}
