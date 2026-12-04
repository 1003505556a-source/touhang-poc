package org.ruoyi.domain.entity.industryfund;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.ruoyi.common.mybatis.core.domain.BaseEntity;

import java.util.Date;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("industry_fund_recognition_task")
public class IndustryFundRecognitionTask extends BaseEntity {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long draftId;
    private Long agentId;
    private String workflowRuntimeId;
    private String status;
    private Integer progress;
    private String currentStage;
    private Integer successFileCount;
    private Integer failedFileCount;
    private Long promptTokens;
    private Long completionTokens;
    private Long retrievalDurationMs;
    private Long llmDurationMs;
    private Long validationDurationMs;
    private Long totalDurationMs;
    private Integer evidenceCount;
    private Integer retryCount;
    private Long mcpDurationMs;
    private Integer mcpCallCount;
    private Integer mcpFallbackCount;
    private String skillSnapshotJson;
    private Date startedAt;
    private Date finishedAt;
    private String errorMessage;
}
