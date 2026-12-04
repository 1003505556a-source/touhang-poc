package org.ruoyi.domain.bo.industryfund;

import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

@Data
public class IndustryFundMaterialBindBo {
    @NotEmpty(message = "请先上传至少一份材料")
    private List<Long> ossIds;
}
