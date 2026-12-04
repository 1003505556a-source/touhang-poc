package org.ruoyi.domain.bo.financialreport;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/** 聊天文档意图路由请求。 */
@Data
public class ChatDocumentIntentBo {

    @NotBlank(message = "解析文档 ID 不能为空")
    @Pattern(regexp = "[a-f0-9]{32}", message = "解析文档 ID 格式不正确")
    private String documentId;

    @NotNull(message = "会话 ID 不能为空")
    private Long sessionId;

    @NotBlank(message = "咨询内容不能为空")
    private String message;

    /** 用户点击明确的处理方式时可跳过模型意图识别。 */
    @Pattern(
        regexp = "|FINANCIAL_ANALYSIS|DOCUMENT_QA|GENERAL_CHAT",
        message = "意图覆盖值不正确"
    )
    private String override;
}
