package org.ruoyi.domain.entity.prompt;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.ruoyi.common.mybatis.core.domain.BaseEntity;

import java.util.Date;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ai_prompt_version")
public class AiPromptVersion extends BaseEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long promptId;
    private Integer version;
    private String content;
    private String variablesJson;
    private String changeLog;
    private String status;
    private String checksum;
    private Date publishTime;
}
