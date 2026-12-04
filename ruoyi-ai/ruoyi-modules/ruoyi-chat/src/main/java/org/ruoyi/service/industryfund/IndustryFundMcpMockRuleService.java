package org.ruoyi.service.industryfund;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.core.service.ConfigService;
import org.ruoyi.common.core.utils.StringUtils;
import org.ruoyi.domain.bo.industryfund.IndustryFundMcpMockRuleBo;
import org.ruoyi.domain.entity.industryfund.IndustryFundMcpMockRule;
import org.ruoyi.mapper.industryfund.IndustryFundMcpMockRuleMapper;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class IndustryFundMcpMockRuleService {
    private final IndustryFundMcpMockRuleMapper mapper;
    private final ConfigService configService;

    public List<IndustryFundMcpMockRule> list() {
        return mapper.selectList(Wrappers.<IndustryFundMcpMockRule>lambdaQuery()
            .orderByAsc(IndustryFundMcpMockRule::getFieldCode));
    }

    public IndustryFundMcpMockRule save(IndustryFundMcpMockRuleBo bo) {
        IndustryFundMcpMockRule entity = bo.getId() == null ? new IndustryFundMcpMockRule() : mapper.selectById(bo.getId());
        if (entity == null) throw new ServiceException("Mock规则不存在");
        entity.setFieldCode(bo.getFieldCode());
        entity.setResponseMode(StringUtils.defaultIfBlank(bo.getResponseMode(), "NORMAL"));
        entity.setDelayMs(Math.min(10_000, Math.max(0, bo.getDelayMs() == null ? 0 : bo.getDelayMs())));
        entity.setErrorCode(bo.getErrorCode()); entity.setErrorMessage(bo.getErrorMessage());
        entity.setStatus(StringUtils.defaultIfBlank(bo.getStatus(), "0"));
        if (entity.getId() == null) mapper.insert(entity); else mapper.updateById(entity);
        return entity;
    }

    public void delete(Long id) { mapper.deleteById(id); }

    /** @return true 表示应返回空结果。 */
    public boolean apply(String fieldCode) {
        if (!Boolean.parseBoolean(configService.getConfigValue("industry.fund.optionMcpFaultEnabled"))) return false;
        IndustryFundMcpMockRule rule = mapper.selectOne(Wrappers.<IndustryFundMcpMockRule>lambdaQuery()
            .eq(IndustryFundMcpMockRule::getFieldCode, fieldCode)
            .eq(IndustryFundMcpMockRule::getStatus, "0").last("limit 1"));
        if (rule == null) return false;
        if (rule.getDelayMs() != null && rule.getDelayMs() > 0) {
            try { TimeUnit.MILLISECONDS.sleep(rule.getDelayMs()); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new ServiceException("Mock延迟被中断"); }
        }
        if ("ERROR".equals(rule.getResponseMode())) {
            throw new ServiceException(StringUtils.defaultIfBlank(rule.getErrorCode(), "MCP_MOCK_ERROR") + ": "
                + StringUtils.defaultIfBlank(rule.getErrorMessage(), "MCP Mock模拟失败"));
        }
        return "EMPTY".equals(rule.getResponseMode());
    }
}
