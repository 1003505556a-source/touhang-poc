package org.ruoyi.service.industryfund;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.mcp.client.DefaultMcpClient;
import dev.langchain4j.mcp.client.McpClient;
import dev.langchain4j.mcp.client.transport.http.StreamableHttpMcpTransport;
import dev.langchain4j.service.tool.ToolExecutionResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.core.service.ConfigService;
import org.ruoyi.common.core.utils.StringUtils;
import org.ruoyi.common.json.utils.JsonUtils;
import org.ruoyi.common.redis.utils.RedisUtils;
import org.ruoyi.common.tenant.helper.TenantHelper;
import org.ruoyi.domain.bo.industryfund.IndustryFundOptionQueryBo;
import org.ruoyi.domain.vo.industryfund.IndustryFundOptionQueryVo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class IndustryFundOptionMcpGateway {
    private static final String CACHE_PREFIX = "industry:fund:mcp:option:";
    private static final String REVISION_ALL = "revision:all";
    private static final String REVISION_MATCH = "revision:match";
    private final ConfigService configService;
    private final Map<String, McpClient> clients = new ConcurrentHashMap<>();

    @Value("${INDUSTRY_FUND_OPTION_MCP_TOKEN:local-dev-only}")
    private String token;

    public IndustryFundOptionQueryVo query(IndustryFundOptionQueryBo bo) {
        return query("industry.fund.optionMcpUrl", "query_industry_fund_options", bo);
    }

    public IndustryFundOptionQueryVo query(String mcpServerConfigKey, String toolName,
                                           IndustryFundOptionQueryBo bo) {
        String tenantId = tenantId();
        String signature = Integer.toHexString((mcpServerConfigKey + "|" + toolName + "|"
            + JsonUtils.toJsonString(bo) + "|" + queryRevision(tenantId, bo.getFieldCode())).hashCode());
        String base = CACHE_PREFIX + tenantId + ":query:" + bo.getFieldCode() + ":" + signature;
        String fresh = RedisUtils.getCacheObject(base + ":fresh");
        if (StringUtils.isNotBlank(fresh)) return parseQuery(fresh, false);
        try {
            IndustryFundOptionQueryVo result = JsonUtils.parseObject(
                call(tenantId, mcpServerConfigKey, toolName, bo), IndustryFundOptionQueryVo.class);
            if (result == null) throw new ServiceException("MCP返回了无效码值结果");
            String json = JsonUtils.toJsonString(result);
            RedisUtils.setCacheObject(base + ":fresh", json, Duration.ofMinutes(configInt("industry.fund.optionMcpFreshMinutes", 5)));
            RedisUtils.setCacheObject(base + ":stale", json, Duration.ofHours(configInt("industry.fund.optionMcpStaleHours", 24)));
            return result;
        } catch (Exception error) {
            String stale = RedisUtils.getCacheObject(base + ":stale");
            if (StringUtils.isNotBlank(stale)) {
                log.warn("码值MCP不可用，使用最近成功缓存: field={}, cause={}", bo.getFieldCode(), error.getMessage());
                return parseQuery(stale, true);
            }
            throw error instanceof ServiceException serviceException ? serviceException
                : new ServiceException("码值MCP不可用且没有可用缓存", error);
        }
    }

    public BatchMatchResult match(Map<String, List<String>> candidates) {
        return match("industry.fund.optionMcpUrl", "match_industry_fund_options", candidates);
    }

    public BatchMatchResult match(String mcpServerConfigKey, String toolName,
                                  Map<String, List<String>> candidates) {
        String tenantId = tenantId();
        List<Map<String, Object>> payload = candidates.entrySet().stream()
            .map(entry -> Map.<String, Object>of("fieldCode", entry.getKey(), "rawValues", entry.getValue())).toList();
        String args = JsonUtils.toJsonString(Map.of("candidates", payload));
        String base = CACHE_PREFIX + tenantId + ":match:"
            + Integer.toHexString((mcpServerConfigKey + "|" + toolName + "|" + args + "|"
                + matchRevision(tenantId)).hashCode());
        String fresh = RedisUtils.getCacheObject(base + ":fresh");
        if (StringUtils.isNotBlank(fresh)) return parseMatch(fresh, false);
        try {
            String json = callRaw(tenantId, mcpServerConfigKey, toolName, args);
            RedisUtils.setCacheObject(base + ":fresh", json, Duration.ofMinutes(configInt("industry.fund.optionMcpFreshMinutes", 5)));
            RedisUtils.setCacheObject(base + ":stale", json, Duration.ofHours(configInt("industry.fund.optionMcpStaleHours", 24)));
            return parseMatch(json, false);
        } catch (Exception error) {
            String stale = RedisUtils.getCacheObject(base + ":stale");
            if (StringUtils.isNotBlank(stale)) return parseMatch(stale, true);
            throw error instanceof ServiceException serviceException ? serviceException
                : new ServiceException("码值MCP匹配失败且没有可用缓存", error);
        }
    }

    public void invalidate(String fieldCode) {
        String tenantId = tenantId();
        RedisUtils.incrAtomicValue(revisionKey(tenantId, "revision:query:" + fieldCode));
        RedisUtils.incrAtomicValue(revisionKey(tenantId, REVISION_MATCH));
    }

    public void invalidateAll() {
        String tenantId = tenantId();
        RedisUtils.incrAtomicValue(revisionKey(tenantId, REVISION_ALL));
    }

    private String queryRevision(String tenantId, String fieldCode) {
        return RedisUtils.getAtomicValue(revisionKey(tenantId, REVISION_ALL)) + ":"
            + RedisUtils.getAtomicValue(revisionKey(tenantId, "revision:query:" + fieldCode));
    }

    private String matchRevision(String tenantId) {
        return RedisUtils.getAtomicValue(revisionKey(tenantId, REVISION_ALL)) + ":"
            + RedisUtils.getAtomicValue(revisionKey(tenantId, REVISION_MATCH));
    }

    private String revisionKey(String tenantId, String revision) {
        return CACHE_PREFIX + tenantId + ":" + revision;
    }

    private String call(String tenantId, String mcpServerConfigKey, String tool, Object arguments) {
        return callRaw(tenantId, mcpServerConfigKey, tool, JsonUtils.toJsonString(arguments));
    }
    private String callRaw(String tenantId, String mcpServerConfigKey, String tool, String arguments) {
        long started = System.currentTimeMillis();
        ToolExecutionResult result = client(tenantId, mcpServerConfigKey).executeTool(ToolExecutionRequest.builder()
            .name(tool).arguments(arguments).build());
        if (result.isError()) throw new ServiceException("码值MCP调用失败: " + result.resultText());
        log.info("[INDUSTRY_FUND_MCP] tool={} tenant={} durationMs={}", tool, tenantId, System.currentTimeMillis() - started);
        return result.resultText();
    }

    private McpClient client(String tenantId, String mcpServerConfigKey) {
        String url = configService.getConfigValue(mcpServerConfigKey);
        if (StringUtils.isBlank(url)) {
            throw new ServiceException("Skill工具指定的MCP服务未配置: " + mcpServerConfigKey);
        }
        int timeout = configInt("industry.fund.optionMcpTimeoutSeconds", 8);
        String key = mcpServerConfigKey + "|" + url + "|" + tenantId + "|"
            + Integer.toHexString(token.hashCode()) + "|" + timeout;
        return clients.computeIfAbsent(key, ignored -> DefaultMcpClient.builder()
            .key("industry-fund-options-" + tenantId)
            .clientName("industry-fund-smart-form").clientVersion("1.0.0")
            .toolExecutionTimeout(Duration.ofSeconds(timeout))
            .transport(StreamableHttpMcpTransport.builder().url(url)
                .timeout(Duration.ofSeconds(timeout))
                .customHeaders(Map.of("X-MCP-Token", token, "X-Tenant-Id", tenantId)).build())
            .build());
    }

    private IndustryFundOptionQueryVo parseQuery(String json, boolean stale) {
        IndustryFundOptionQueryVo value = JsonUtils.parseObject(json, IndustryFundOptionQueryVo.class);
        if (value == null) throw new ServiceException("MCP缓存数据无效");
        value.setStale(stale); return value;
    }
    @SuppressWarnings("unchecked")
    private BatchMatchResult parseMatch(String json, boolean stale) {
        Map<String, Object> root = JsonUtils.parseObject(json, Map.class);
        if (root == null || !(root.get("matches") instanceof List<?> list)) throw new ServiceException("MCP匹配结果无效");
        return new BatchMatchResult((List<Map<String, Object>>) (List<?>) list, stale);
    }
    private String tenantId() { return StringUtils.defaultIfBlank(TenantHelper.getTenantId(), "000000"); }
    private int configInt(String key, int fallback) {
        try { String value = configService.getConfigValue(key); return StringUtils.isBlank(value) ? fallback : Math.max(1, Integer.parseInt(value)); }
        catch (RuntimeException ignored) { return fallback; }
    }
    public record BatchMatchResult(List<Map<String, Object>> matches, boolean stale) {}
}
