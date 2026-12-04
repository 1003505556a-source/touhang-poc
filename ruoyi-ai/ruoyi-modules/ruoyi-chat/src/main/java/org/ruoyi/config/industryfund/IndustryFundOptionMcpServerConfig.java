package org.ruoyi.config.industryfund;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.server.transport.ServerTransportSecurityException;
import io.modelcontextprotocol.server.transport.WebMvcStatelessServerTransport;
import io.modelcontextprotocol.spec.McpSchema;
import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.json.utils.JsonUtils;
import org.ruoyi.common.tenant.helper.TenantHelper;
import org.ruoyi.domain.vo.industryfund.IndustryFundOptionQueryVo;
import org.ruoyi.domain.vo.industryfund.IndustryFundOptionVo;
import org.ruoyi.service.industryfund.IndustryFundMcpMockRuleService;
import org.ruoyi.service.industryfund.IndustryFundOptionService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;

import java.util.*;

@Configuration
@RequiredArgsConstructor
public class IndustryFundOptionMcpServerConfig {
    private static final String TENANT_CONTEXT = "tenantId";
    private final IndustryFundOptionService optionService;
    private final IndustryFundMcpMockRuleService mockRuleService;

    @Value("${INDUSTRY_FUND_OPTION_MCP_TOKEN:local-dev-only}")
    private String token;

    @Bean
    public WebMvcStatelessServerTransport industryFundOptionMcpTransport() {
        return WebMvcStatelessServerTransport.builder()
            .messageEndpoint("/mcp/industry-fund-options")
            .contextExtractor(request -> McpTransportContext.create(Map.of(
                TENANT_CONTEXT, request.headers().firstHeader("X-Tenant-Id") == null
                    ? "000000" : request.headers().firstHeader("X-Tenant-Id"))))
            .securityValidator(headers -> {
                String supplied = firstHeader(headers, "X-MCP-Token");
                String tenantId = firstHeader(headers, "X-Tenant-Id");
                if (!Objects.equals(token, supplied)) throw new ServerTransportSecurityException(401, "Invalid MCP token");
                if (tenantId == null || !tenantId.matches("[A-Za-z0-9_-]{1,20}")) {
                    throw new ServerTransportSecurityException(400, "Invalid tenant header");
                }
            }).build();
    }

    @Bean
    public RouterFunction<ServerResponse> industryFundOptionMcpRouter(WebMvcStatelessServerTransport transport) {
        return transport.getRouterFunction();
    }

    @Bean(destroyMethod = "close")
    public McpStatelessSyncServer industryFundOptionMcpServer(WebMvcStatelessServerTransport transport) {
        return McpServer.sync(transport)
            .serverInfo("industry-fund-option-server", "1.0.0")
            .instructions("产业基金智能填单码值查询与匹配工具。")
            .toolCall(tool("query_industry_fund_options", "分页查询智能填单字段码值", """
                {"type":"object","properties":{"fieldCode":{"type":"string"},"keyword":{"type":"string"},
                "parentValue":{"type":"string"},"includeDisabled":{"type":"boolean"},"cursor":{"type":"string"},
                "limit":{"type":"integer","minimum":1,"maximum":500}},"required":["fieldCode"],"additionalProperties":false}
                """), (context, request) -> execute(context, () -> query(request.arguments())))
            .toolCall(tool("match_industry_fund_options", "批量匹配智能填单抽取值", """
                {"type":"object","properties":{"candidates":{"type":"array","items":{"type":"object",
                "properties":{"fieldCode":{"type":"string"},"rawValues":{"type":"array","items":{"type":"string"}}},
                "required":["fieldCode","rawValues"],"additionalProperties":false}}},"required":["candidates"],"additionalProperties":false}
                """), (context, request) -> execute(context, () -> match(request.arguments())))
            .toolCall(tool("get_industry_fund_option_fields", "列出智能填单码值字段", """
                {"type":"object","properties":{},"additionalProperties":false}
                """), (context, request) -> execute(context, () -> Map.of("fields", optionService.fields())))
            .build();
    }

    private Object query(Map<String, Object> arguments) {
        String fieldCode = text(arguments.get("fieldCode"));
        if (mockRuleService.apply(fieldCode)) {
            IndustryFundOptionQueryVo empty = new IndustryFundOptionQueryVo();
            empty.setItems(List.of()); empty.setVersion(optionService.version(fieldCode)); empty.setFetchedAt(new Date());
            return empty;
        }
        return optionService.query(fieldCode, text(arguments.get("keyword")), text(arguments.get("parentValue")),
            Boolean.TRUE.equals(arguments.get("includeDisabled")), text(arguments.get("cursor")), integer(arguments.get("limit"), 100));
    }

    @SuppressWarnings("unchecked")
    private Object match(Map<String, Object> arguments) {
        List<Map<String, Object>> candidates = arguments.get("candidates") instanceof List<?> list
            ? (List<Map<String, Object>>) (List<?>) list : List.of();
        Set<String> fields = new LinkedHashSet<>();
        for (Map<String, Object> candidate : candidates) fields.add(text(candidate.get("fieldCode")));
        Map<String, List<IndustryFundOptionVo>> index = optionService.listActiveByFields(fields);
        List<Map<String, Object>> results = new ArrayList<>();
        for (Map<String, Object> candidate : candidates) {
            String fieldCode = text(candidate.get("fieldCode"));
            boolean empty = mockRuleService.apply(fieldCode);
            List<?> rawValues = candidate.get("rawValues") instanceof List<?> list ? list : List.of();
            for (Object rawValue : rawValues) {
                String input = text(rawValue);
                IndustryFundOptionService.MatchResult found = empty ? null
                    : optionService.match(input, index.getOrDefault(fieldCode, List.of()));
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("fieldCode", fieldCode); item.put("input", input); item.put("matched", found != null);
                if (found != null) { item.put("value", found.value()); item.put("label", found.label()); item.put("score", found.score()); }
                results.add(item);
            }
        }
        return Map.of("matches", results, "versions", fields.stream().collect(java.util.stream.Collectors.toMap(
            field -> field, optionService::version, (left, right) -> left, LinkedHashMap::new)));
    }

    private McpSchema.CallToolResult execute(McpTransportContext context, java.util.function.Supplier<Object> work) {
        String tenantId = Objects.toString(context.get(TENANT_CONTEXT), "000000");
        try {
            Object value = TenantHelper.dynamic(tenantId, work);
            String json = JsonUtils.toJsonString(value);
            return McpSchema.CallToolResult.builder().content(List.of(new McpSchema.TextContent(json)))
                .structuredContent(value).isError(false).build();
        } catch (Exception e) {
            String message = e instanceof ServiceException ? e.getMessage() : "MCP工具执行失败";
            return McpSchema.CallToolResult.builder().content(List.of(new McpSchema.TextContent(message)))
                .isError(true).build();
        }
    }

    private McpSchema.Tool tool(String name, String description, String schema) {
        return McpSchema.Tool.builder().name(name).description(description)
            .inputSchema(McpJsonDefaults.getMapper(), schema).build();
    }
    private static String firstHeader(Map<String, List<String>> headers, String name) {
        return headers.entrySet().stream().filter(entry -> entry.getKey().equalsIgnoreCase(name))
            .flatMap(entry -> entry.getValue().stream()).findFirst().orElse(null);
    }
    private static String text(Object value) { return value == null ? null : value.toString(); }
    private static int integer(Object value, int fallback) {
        if (value instanceof Number number) return number.intValue();
        try { return Integer.parseInt(text(value)); } catch (Exception ignored) { return fallback; }
    }
}
