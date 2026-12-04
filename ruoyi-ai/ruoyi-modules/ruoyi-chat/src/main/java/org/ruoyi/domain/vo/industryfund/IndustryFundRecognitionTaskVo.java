package org.ruoyi.domain.vo.industryfund;

import lombok.Data;

import java.util.Date;

@Data
public class IndustryFundRecognitionTaskVo {
    private Long id;
    private Long draftId;
    private Long agentId;
    private String status;
    private Integer progress;
    private String currentStage;
    private Integer successFileCount;
    private Integer failedFileCount;
    private Date startedAt;
    private Date finishedAt;
    private String errorMessage;
    private Integer suggestionCount;
    private Long retrievalDurationMs;
    private Long llmDurationMs;
    private Long validationDurationMs;
    private Long totalDurationMs;
    private Integer evidenceCount;
    private Long promptTokens;
    private Long completionTokens;
    private Integer retryCount;
    private Long mcpDurationMs;
    private Integer mcpCallCount;
    private Integer mcpFallbackCount;
    private Object skillSnapshot;
}
