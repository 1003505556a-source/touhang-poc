package org.ruoyi.domain.vo.industryfund;

import lombok.Data;

import java.util.Date;
import java.util.List;

@Data
public class IndustryFundOptionQueryVo {
    private List<IndustryFundOptionVo> items;
    private String nextCursor;
    private String version;
    private boolean stale;
    private Date fetchedAt;
}
