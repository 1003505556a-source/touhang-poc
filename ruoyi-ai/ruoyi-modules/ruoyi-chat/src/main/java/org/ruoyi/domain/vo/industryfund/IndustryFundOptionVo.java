package org.ruoyi.domain.vo.industryfund;

import lombok.Data;

@Data
public class IndustryFundOptionVo {
    private Long id;
    private String fieldCode;
    private String value;
    private String label;
    private String aliases;
    private String parentValue;
    private Integer sortOrder;
    private String status;
}
