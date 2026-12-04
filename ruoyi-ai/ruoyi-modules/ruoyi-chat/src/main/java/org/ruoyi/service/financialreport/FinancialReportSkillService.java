package org.ruoyi.service.financialreport;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.json.utils.JsonUtils;
import org.ruoyi.config.FinancialReportAgentProperties;
import org.ruoyi.domain.bo.financialreport.FinancialReportSkillBo;
import org.ruoyi.domain.vo.financialreport.FinancialReportSkillVo;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.List;

/**
 * 通过 Python 财报智能体管理文件型 Agent Skill，并在写入后触发热加载。
 */
@Slf4j
@Service
public class FinancialReportSkillService {

    private static final String ROOT = "/api/admin/financial-report-skills";

    private final FinancialReportAgentProperties properties;
    private final RestClient restClient;

    public FinancialReportSkillService(FinancialReportAgentProperties properties) {
        this.properties = properties;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.getConnectTimeoutMs());
        requestFactory.setReadTimeout(properties.getReadTimeoutMs());
        this.restClient = RestClient.builder()
            .baseUrl(trimTrailingSlash(properties.getBaseUrl()))
            .requestFactory(requestFactory)
            .build();
    }

    public List<FinancialReportSkillVo> list() {
        JsonNode root = request("查询", () -> restClient.get().uri(ROOT).retrieve().body(String.class));
        JsonNode items = root.path("items");
        List<FinancialReportSkillVo> result = JsonUtils.parseObject(
            items.toString(), new TypeReference<List<FinancialReportSkillVo>>() { }
        );
        return result == null ? List.of() : result;
    }

    public FinancialReportSkillVo get(String skillName) {
        JsonNode node = request("查看", () -> restClient.get()
            .uri(ROOT + "/{skillName}", skillName).retrieve().body(String.class));
        return parseSkill(node);
    }

    public FinancialReportSkillVo create(FinancialReportSkillBo bo) {
        JsonNode node = request("新增", () -> restClient.post()
            .uri(ROOT).body(bo).retrieve().body(String.class));
        return parseSkill(node);
    }

    public FinancialReportSkillVo update(String skillName, FinancialReportSkillBo bo) {
        if (!skillName.equals(bo.getSkillName())) {
            throw new ServiceException("Skill 编码不允许在修改时变更");
        }
        JsonNode node = request("修改", () -> restClient.put()
            .uri(ROOT + "/{skillName}", skillName).body(bo).retrieve().body(String.class));
        return parseSkill(node);
    }

    public void delete(String skillName) {
        request("删除", () -> restClient.delete()
            .uri(ROOT + "/{skillName}", skillName).retrieve().body(String.class));
    }

    private FinancialReportSkillVo parseSkill(JsonNode node) {
        FinancialReportSkillVo result = JsonUtils.parseObject(node.toString(), FinancialReportSkillVo.class);
        if (result == null || result.getSkillName() == null) {
            throw new ServiceException("财报智能体返回了无效的 Skill 数据");
        }
        return result;
    }

    private JsonNode request(String operation, AgentRequest request) {
        ensureEnabled();
        try {
            String body = request.execute();
            JsonNode result = JsonUtils.parseObject(body, JsonNode.class);
            if (result == null || result.isNull()) {
                throw new ServiceException("财报智能体返回了空响应");
            }
            return result;
        } catch (ServiceException e) {
            throw e;
        } catch (RestClientResponseException e) {
            String message = readAgentError(e.getResponseBodyAsString());
            log.warn("财报 Skill {}失败, status={}, message={}", operation, e.getStatusCode(), message);
            throw new ServiceException(message);
        } catch (Exception e) {
            log.error("财报 Skill {}失败", operation, e);
            throw new ServiceException("财报智能体不可用，请确认 Python 服务已启动：" + safeMessage(e));
        }
    }

    private void ensureEnabled() {
        if (!properties.isEnabled()) {
            throw new ServiceException("财报智能体未启用");
        }
    }

    private String readAgentError(String body) {
        try {
            JsonNode node = JsonUtils.parseObject(body, JsonNode.class);
            if (node != null && node.path("error").isTextual()) {
                return node.path("error").asText();
            }
        } catch (Exception ignored) {
            // Fall through to a bounded plain-text message.
        }
        return body == null || body.isBlank()
            ? "财报智能体请求失败"
            : body.substring(0, Math.min(body.length(), 300));
    }

    private String safeMessage(Exception e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }

    private static String trimTrailingSlash(String value) {
        String result = value == null ? "" : value.trim();
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    @FunctionalInterface
    private interface AgentRequest {
        String execute();
    }
}
