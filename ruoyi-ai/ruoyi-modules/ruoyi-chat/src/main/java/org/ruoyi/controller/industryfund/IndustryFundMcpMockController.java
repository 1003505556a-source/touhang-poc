package org.ruoyi.controller.industryfund;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.domain.R;
import org.ruoyi.domain.bo.industryfund.IndustryFundMcpMockRuleBo;
import org.ruoyi.domain.bo.industryfund.IndustryFundOptionBo;
import org.ruoyi.domain.bo.industryfund.IndustryFundOptionQueryBo;
import org.ruoyi.domain.entity.industryfund.IndustryFundMcpMockRule;
import org.ruoyi.domain.vo.industryfund.IndustryFundOptionQueryVo;
import org.ruoyi.domain.vo.industryfund.IndustryFundOptionVo;
import org.ruoyi.service.industryfund.IndustryFundMcpMockRuleService;
import org.ruoyi.service.industryfund.IndustryFundOptionMcpGateway;
import org.ruoyi.service.industryfund.IndustryFundOptionService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Objects;

@RestController
@RequiredArgsConstructor
@RequestMapping("/industry-fund/mcp-mock")
public class IndustryFundMcpMockController {
    private final IndustryFundOptionService optionService;
    private final IndustryFundOptionMcpGateway gateway;
    private final IndustryFundMcpMockRuleService ruleService;

    @SaCheckPermission("industry:fund:mock:list")
    @PostMapping("/options/query")
    public R<IndustryFundOptionQueryVo> query(@Valid @RequestBody IndustryFundOptionQueryBo bo) {
        // 管理列表必须读取真实数据源，不能被 MCP 客户端缓存遮住刚完成的增删改。
        return R.ok(optionService.query(bo.getFieldCode(), bo.getKeyword(), bo.getParentValue(),
            bo.isIncludeDisabled(), bo.getCursor(), bo.getLimit() == null ? 100 : bo.getLimit()));
    }

    @PostMapping("/options")
    public R<IndustryFundOptionVo> saveOption(@Valid @RequestBody IndustryFundOptionBo bo) {
        StpUtil.checkPermission(bo.getId() == null
            ? "industry:fund:mock:add"
            : "industry:fund:mock:edit");
        IndustryFundOptionVo existing = bo.getId() == null ? null : optionService.get(bo.getId());
        IndustryFundOptionVo saved = optionService.save(bo);
        if (existing != null && !Objects.equals(existing.getFieldCode(), saved.getFieldCode())) {
            gateway.invalidate(existing.getFieldCode());
        }
        gateway.invalidate(saved.getFieldCode());
        return R.ok(saved);
    }

    @SaCheckPermission("industry:fund:mock:remove")
    @DeleteMapping("/options/{id}")
    public R<Void> deleteOption(@PathVariable Long id) {
        IndustryFundOptionVo existing = optionService.get(id);
        optionService.delete(id);
        if (existing != null) gateway.invalidate(existing.getFieldCode());
        return R.ok();
    }

    @SaCheckPermission("industry:fund:mock:edit")
    @PostMapping("/options/reset-seed")
    public R<Integer> resetSeed() {
        int count = optionService.resetSeed(); gateway.invalidateAll(); return R.ok(count);
    }

    @SaCheckPermission("industry:fund:mock:query")
    @GetMapping("/rules")
    public R<List<IndustryFundMcpMockRule>> rules() { return R.ok(ruleService.list()); }

    @SaCheckPermission("industry:fund:mock:fault")
    @PostMapping("/rules")
    public R<IndustryFundMcpMockRule> saveRule(@Valid @RequestBody IndustryFundMcpMockRuleBo bo) {
        IndustryFundMcpMockRule result = ruleService.save(bo); gateway.invalidate(result.getFieldCode()); return R.ok(result);
    }

    @SaCheckPermission("industry:fund:mock:fault")
    @DeleteMapping("/rules/{id}")
    public R<Void> deleteRule(@PathVariable Long id) { ruleService.delete(id); gateway.invalidateAll(); return R.ok(); }

    @SaCheckPermission("industry:fund:mock:test")
    @PostMapping("/test")
    public R<IndustryFundOptionQueryVo> test(@Valid @RequestBody IndustryFundOptionQueryBo bo) {
        gateway.invalidate(bo.getFieldCode()); return R.ok(gateway.query(bo));
    }
}
