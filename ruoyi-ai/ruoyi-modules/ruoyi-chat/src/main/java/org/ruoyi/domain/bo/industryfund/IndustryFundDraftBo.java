package org.ruoyi.domain.bo.industryfund;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.ruoyi.common.core.validate.EditGroup;

@Data
public class IndustryFundDraftBo {
    @NotNull(message = "草稿ID不能为空", groups = EditGroup.class)
    private Long id;
    @NotBlank(message = "项目名称不能为空")
    private String projectName;
    private String status;
    private Object formData;
    private Object sourceDetails;
}
