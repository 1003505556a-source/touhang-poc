package org.ruoyi.domain.bo.industryfund;

import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

@Data
public class IndustryFundSuggestionApplyBo {
    @NotEmpty(message = "请选择至少一个识别结果")
    private List<Long> suggestionIds;
}
