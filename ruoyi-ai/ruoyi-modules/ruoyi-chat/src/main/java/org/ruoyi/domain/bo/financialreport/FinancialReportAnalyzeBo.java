package org.ruoyi.domain.bo.financialreport;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 财报流式分析请求。
 */
@Data
public class FinancialReportAnalyzeBo {

    @NotBlank(message = "上传文件 ID 不能为空")
    private String uploadId;

    @NotNull(message = "会话 ID 不能为空")
    private Long sessionId;

    private String instruction;

    private String fileName;

    @NotBlank(message = "分析模型不能为空")
    private String modelName;
}
