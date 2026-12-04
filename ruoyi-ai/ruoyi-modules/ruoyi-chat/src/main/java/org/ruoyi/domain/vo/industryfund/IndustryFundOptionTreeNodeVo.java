package org.ruoyi.domain.vo.industryfund;

import lombok.Getter;

import java.util.ArrayList;
import java.util.List;

@Getter
public class IndustryFundOptionTreeNodeVo extends IndustryFundOptionVo {
    private final List<IndustryFundOptionTreeNodeVo> children = new ArrayList<>();
}
