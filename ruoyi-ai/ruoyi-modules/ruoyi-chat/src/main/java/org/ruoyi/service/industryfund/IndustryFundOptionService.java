package org.ruoyi.service.industryfund;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.core.utils.StringUtils;
import org.ruoyi.common.json.utils.JsonUtils;
import org.ruoyi.domain.bo.industryfund.IndustryFundOptionBo;
import org.ruoyi.domain.entity.industryfund.IndustryFundOption;
import org.ruoyi.domain.vo.industryfund.IndustryFundOptionVo;
import org.ruoyi.domain.vo.industryfund.IndustryFundOptionQueryVo;
import org.ruoyi.domain.vo.industryfund.IndustryFundOptionTreeNodeVo;
import org.ruoyi.mapper.industryfund.IndustryFundOptionMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Service
@RequiredArgsConstructor
public class IndustryFundOptionService {
    private final IndustryFundOptionMapper optionMapper;
    private final AtomicBoolean initialized = new AtomicBoolean(false);

    public List<IndustryFundOptionVo> list(String fieldCode, String keyword, boolean includeDisabled) {
        ensureSeeded();
        return optionMapper.selectList(Wrappers.<IndustryFundOption>lambdaQuery()
                .eq(IndustryFundOption::getFieldCode, fieldCode)
                .eq(!includeDisabled, IndustryFundOption::getStatus, "0")
                .and(StringUtils.isNotBlank(keyword), w -> w.eq(IndustryFundOption::getOptionValue, keyword)
                    .or().like(IndustryFundOption::getOptionLabel, keyword)
                    .or().like(IndustryFundOption::getAliases, keyword))
                .orderByAsc(IndustryFundOption::getSortOrder).orderByAsc(IndustryFundOption::getOptionLabel)
                .last("limit 500"))
            .stream().map(this::toVo).toList();
    }

    /** 仅供字段契约标记为 tree-select 的层级码值使用。 */
    public List<IndustryFundOptionTreeNodeVo> tree(String fieldCode, boolean includeDisabled) {
        ensureSeeded();
        List<IndustryFundOptionVo> values = optionMapper.selectList(Wrappers.<IndustryFundOption>lambdaQuery()
                .eq(IndustryFundOption::getFieldCode, fieldCode)
                .eq(!includeDisabled, IndustryFundOption::getStatus, "0")
                .orderByAsc(IndustryFundOption::getSortOrder).orderByAsc(IndustryFundOption::getOptionLabel))
            .stream().map(this::toVo).toList();
        Map<String, IndustryFundOptionTreeNodeVo> byValue = new LinkedHashMap<>();
        for (IndustryFundOptionVo value : values) {
            if (StringUtils.isBlank(value.getValue()) || byValue.containsKey(value.getValue())) continue;
            IndustryFundOptionTreeNodeVo node = new IndustryFundOptionTreeNodeVo();
            node.setId(value.getId()); node.setFieldCode(value.getFieldCode()); node.setValue(value.getValue());
            node.setLabel(value.getLabel()); node.setAliases(value.getAliases()); node.setParentValue(value.getParentValue());
            node.setSortOrder(value.getSortOrder()); node.setStatus(value.getStatus());
            byValue.put(node.getValue(), node);
        }
        List<IndustryFundOptionTreeNodeVo> roots = new ArrayList<>();
        for (IndustryFundOptionTreeNodeVo node : byValue.values()) {
            IndustryFundOptionTreeNodeVo parent = byValue.get(node.getParentValue());
            if (parent == null || node.getValue().equals(node.getParentValue()) || hasParentCycle(node.getValue(), byValue)) roots.add(node);
            else parent.getChildren().add(node);
        }
        return roots;
    }

    private boolean hasParentCycle(String value, Map<String, IndustryFundOptionTreeNodeVo> byValue) {
        Set<String> seen = new HashSet<>(); String current = value;
        while (seen.add(current)) {
            IndustryFundOptionTreeNodeVo node = byValue.get(current);
            if (node == null || StringUtils.isBlank(node.getParentValue())) return false;
            current = node.getParentValue();
        }
        return true;
    }

    /** MCP Server 使用的分页查询。cursor 是从零开始的偏移量。 */
    public IndustryFundOptionQueryVo query(String fieldCode, String keyword, String parentValue,
                                           boolean includeDisabled, String cursor, int requestedLimit) {
        ensureSeeded();
        int offset;
        try { offset = Math.max(0, Integer.parseInt(StringUtils.defaultIfBlank(cursor, "0"))); }
        catch (NumberFormatException ignored) { offset = 0; }
        int limit = Math.min(500, Math.max(1, requestedLimit));
        List<IndustryFundOption> entities = optionMapper.selectList(Wrappers.<IndustryFundOption>lambdaQuery()
            .eq(IndustryFundOption::getFieldCode, fieldCode)
            .eq(!includeDisabled, IndustryFundOption::getStatus, "0")
            .eq(StringUtils.isNotBlank(parentValue), IndustryFundOption::getParentValue, parentValue)
            .and(StringUtils.isNotBlank(keyword), w -> w.eq(IndustryFundOption::getOptionValue, keyword)
                .or().like(IndustryFundOption::getOptionLabel, keyword)
                .or().like(IndustryFundOption::getAliases, keyword))
            .orderByAsc(IndustryFundOption::getSortOrder).orderByAsc(IndustryFundOption::getId)
            .last("limit " + offset + "," + (limit + 1)));
        boolean hasMore = entities.size() > limit;
        if (hasMore) entities = entities.subList(0, limit);
        IndustryFundOptionQueryVo result = new IndustryFundOptionQueryVo();
        result.setItems(entities.stream().map(this::toVo).toList());
        result.setNextCursor(hasMore ? Integer.toString(offset + limit) : null);
        result.setVersion(version(fieldCode));
        result.setFetchedAt(new Date());
        return result;
    }

    public List<String> fields() {
        ensureSeeded();
        return optionMapper.selectList(Wrappers.<IndustryFundOption>lambdaQuery()
                .select(IndustryFundOption::getFieldCode)
                .groupBy(IndustryFundOption::getFieldCode)
                .orderByAsc(IndustryFundOption::getFieldCode))
            .stream().map(IndustryFundOption::getFieldCode).filter(StringUtils::isNotBlank).distinct().toList();
    }

    public String version(String fieldCode) {
        IndustryFundOption latest = optionMapper.selectOne(Wrappers.<IndustryFundOption>lambdaQuery()
            .eq(IndustryFundOption::getFieldCode, fieldCode)
            .orderByDesc(IndustryFundOption::getUpdateTime).orderByDesc(IndustryFundOption::getId)
            .last("limit 1"));
        long count = optionMapper.selectCount(Wrappers.<IndustryFundOption>lambdaQuery()
            .eq(IndustryFundOption::getFieldCode, fieldCode));
        long updated = latest == null || latest.getUpdateTime() == null ? 0 : latest.getUpdateTime().getTime();
        return Long.toHexString(updated) + "-" + count;
    }

    public IndustryFundOptionVo save(IndustryFundOptionBo bo) {
        ensureSeeded();
        IndustryFundOption entity = bo.getId() == null ? new IndustryFundOption() : optionMapper.selectById(bo.getId());
        if (entity == null) throw new ServiceException("码值不存在");
        entity.setFieldCode(bo.getFieldCode()); entity.setOptionValue(bo.getOptionValue());
        entity.setOptionLabel(bo.getOptionLabel()); entity.setAliases(bo.getAliases()); entity.setParentValue(bo.getParentValue());
        entity.setSortOrder(bo.getSortOrder() == null ? 0 : bo.getSortOrder());
        entity.setStatus(StringUtils.defaultIfBlank(bo.getStatus(), "0")); entity.setDelFlag("0");
        if (bo.getId() == null) optionMapper.insert(entity); else optionMapper.updateById(entity);
        return toVo(entity);
    }

    public void delete(Long id) { optionMapper.deleteById(id); }

    public IndustryFundOptionVo get(Long id) {
        IndustryFundOption entity = optionMapper.selectById(id);
        return entity == null ? null : toVo(entity);
    }

    public MatchResult match(String fieldCode, String raw) {
        return match(raw, list(fieldCode, null, false));
    }

    /**
     * 一次加载本次识别涉及的所有启用码值，避免逐字段 N+1 查询。
     */
    public Map<String, List<IndustryFundOptionVo>> listActiveByFields(Collection<String> fieldCodes) {
        ensureSeeded();
        if (fieldCodes == null || fieldCodes.isEmpty()) return Map.of();
        List<String> codes = fieldCodes.stream().filter(StringUtils::isNotBlank).distinct().toList();
        if (codes.isEmpty()) return Map.of();
        Map<String, List<IndustryFundOptionVo>> result = new LinkedHashMap<>();
        for (IndustryFundOption option : optionMapper.selectList(Wrappers.<IndustryFundOption>lambdaQuery()
                .in(IndustryFundOption::getFieldCode, codes)
                .eq(IndustryFundOption::getStatus, "0")
                .orderByAsc(IndustryFundOption::getFieldCode)
                .orderByAsc(IndustryFundOption::getSortOrder)
                .orderByAsc(IndustryFundOption::getOptionLabel))) {
            result.computeIfAbsent(option.getFieldCode(), ignored -> new ArrayList<>()).add(toVo(option));
        }
        log.info("[INDUSTRY_FUND_OPTION] stage=BATCH_LOAD fieldCount={} optionCount={}",
            codes.size(), result.values().stream().mapToInt(List::size).sum());
        return result;
    }

    public MatchResult match(String raw, Collection<IndustryFundOptionVo> options) {
        if (StringUtils.isBlank(raw)) return null;
        String needle = normalize(raw);
        MatchResult best = null;
        for (IndustryFundOptionVo option : options == null ? List.<IndustryFundOptionVo>of() : options) {
            double score = similarity(needle, normalize(option.getLabel()));
            for (String alias : StringUtils.defaultString(option.getAliases()).split("[,，;/]") ) {
                score = Math.max(score, similarity(needle, normalize(alias)));
            }
            if (best == null || score > best.score()) best = new MatchResult(option.getValue(), option.getLabel(), score);
        }
        return best != null && best.score() >= .72 ? best : null;
    }

    @Transactional(rollbackFor = Exception.class)
    public int resetSeed() {
        optionMapper.delete(Wrappers.<IndustryFundOption>lambdaQuery());
        initialized.set(false);
        return ensureSeeded();
    }

    private int ensureSeeded() {
        if (initialized.get()) return 0;
        synchronized (initialized) {
            if (initialized.get()) return 0;
            if (optionMapper.selectCount(Wrappers.<IndustryFundOption>lambdaQuery()) > 0) {
                initialized.set(true); return 0;
            }
            try {
                List<IndustryFundOption> batch = new ArrayList<>(500);
                int sort = 0;
                for (String resourceName : List.of("industry-fund/options-seed.json", "industry-fund/options-seed-supplement.json")) {
                    try (InputStream in = new ClassPathResource(resourceName).getInputStream()) {
                        List<Map<String, Object>> rows = JsonUtils.getObjectMapper().readValue(in,
                            new TypeReference<List<Map<String, Object>>>() { });
                        for (Map<String, Object> row : rows) {
                            IndustryFundOption item = new IndustryFundOption();
                            item.setFieldCode(Objects.toString(row.get("fieldCode"), ""));
                            item.setOptionValue(Objects.toString(row.get("optionValue"), ""));
                            item.setOptionLabel(Objects.toString(row.get("optionLabel"), ""));
                            item.setAliases(Objects.toString(row.get("aliases"), ""));
                            item.setParentValue(row.get("parentValue") == null ? null : row.get("parentValue").toString());
                            item.setSortOrder(sort++); item.setStatus("0"); item.setDelFlag("0"); batch.add(item);
                            if (batch.size() == 500) { optionMapper.insertBatch(batch); batch.clear(); }
                        }
                    }
                }
                if (!batch.isEmpty()) optionMapper.insertBatch(batch);
                initialized.set(true); return sort;
            } catch (Exception e) {
                throw new ServiceException("初始化产业基金码值失败", e);
            }
        }
    }

    private IndustryFundOptionVo toVo(IndustryFundOption item) {
        IndustryFundOptionVo vo = new IndustryFundOptionVo(); vo.setId(item.getId()); vo.setFieldCode(item.getFieldCode());
        vo.setValue(item.getOptionValue()); vo.setLabel(item.getOptionLabel()); vo.setAliases(item.getAliases());
        vo.setParentValue(item.getParentValue()); vo.setSortOrder(item.getSortOrder()); vo.setStatus(item.getStatus()); return vo;
    }
    private String normalize(String value) { return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("[\\s()（）有限责任公司股份]", ""); }
    private double similarity(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return 0; if (a.equals(b)) return 1;
        if (a.contains(b) || b.contains(a)) return .9;
        int[] prev = new int[b.length() + 1]; for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) { int[] cur = new int[b.length() + 1]; cur[0] = i;
            for (int j = 1; j <= b.length(); j++) cur[j] = Math.min(Math.min(cur[j-1]+1, prev[j]+1), prev[j-1]+(a.charAt(i-1)==b.charAt(j-1)?0:1)); prev=cur; }
        return 1D - (double) prev[b.length()] / Math.max(a.length(), b.length());
    }
    public record MatchResult(String value, String label, double score) { }
}
