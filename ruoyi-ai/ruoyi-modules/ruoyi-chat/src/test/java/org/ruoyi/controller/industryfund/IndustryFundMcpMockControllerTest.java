package org.ruoyi.controller.industryfund;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.ruoyi.common.core.domain.R;
import org.ruoyi.domain.bo.industryfund.IndustryFundOptionQueryBo;
import org.ruoyi.domain.vo.industryfund.IndustryFundOptionQueryVo;
import org.ruoyi.service.industryfund.IndustryFundMcpMockRuleService;
import org.ruoyi.service.industryfund.IndustryFundOptionMcpGateway;
import org.ruoyi.service.industryfund.IndustryFundOptionService;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("dev")
class IndustryFundMcpMockControllerTest {
    private final IndustryFundOptionService optionService = mock(IndustryFundOptionService.class);
    private final IndustryFundOptionMcpGateway gateway = mock(IndustryFundOptionMcpGateway.class);
    private final IndustryFundMcpMockRuleService ruleService = mock(IndustryFundMcpMockRuleService.class);
    private final IndustryFundMcpMockController controller =
        new IndustryFundMcpMockController(optionService, gateway, ruleService);

    @Test
    void managementQueryReadsSourceDataInsteadOfCachedMcpResult() {
        IndustryFundOptionQueryBo query = new IndustryFundOptionQueryBo();
        query.setFieldCode("companyId");
        query.setKeyword("测试企业");
        query.setIncludeDisabled(true);
        query.setLimit(500);
        IndustryFundOptionQueryVo expected = new IndustryFundOptionQueryVo();
        when(optionService.query("companyId", "测试企业", null, true, null, 500))
            .thenReturn(expected);

        R<IndustryFundOptionQueryVo> result = controller.query(query);

        assertSame(expected, result.getData());
        verify(optionService).query("companyId", "测试企业", null, true, null, 500);
        verifyNoInteractions(gateway);
    }
}
