package org.ruoyi.domain.bo.industryfund;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class IndustryFundPromptDraftBo {
    @NotBlank(message = "Prompt 内容不能为空")
    @Size(max = 100_000, message = "Prompt 内容不能超过100000个字符")
    private String content;

    @Size(max = 500, message = "变更说明不能超过500个字符")
    private String changeLog;
}
