package org.ruoyi.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * AI 财报分析 Python 侧车服务配置。
 */
@Data
@Component
@ConfigurationProperties(prefix = "financial-report.agent")
public class FinancialReportAgentProperties {

    /** 是否启用财报分析入口。 */
    private boolean enabled = true;

    /** Python 智能体服务地址。 */
    private String baseUrl = "http://127.0.0.1:8000";

    /** 建立连接超时（毫秒）。 */
    private int connectTimeoutMs = 10_000;

    /** PDF 解析与 DeepSeek 推理读取超时（毫秒）。 */
    private int readTimeoutMs = 1_800_000;

    /** 模型首个 token 最大等待时间（毫秒）。 */
    private int firstTokenTimeoutMs = 120_000;

    /** 模型生成首个 token 前向前端发送进度心跳的间隔（毫秒）。 */
    private int progressIntervalMs = 15_000;

    /** 分维度生成的最大并行数，避免过度占用模型供应商配额。 */
    private int dimensionParallelism = 3;

    /** 单个维度模型调用超时（毫秒）。 */
    private int dimensionTimeoutMs = 180_000;

    /** 单个维度最大输出 token 数。 */
    private int dimensionMaxOutputTokens = 3_500;

    /** 单个 PDF 最大字节数。 */
    private long maxFileBytes = 100L * 1024 * 1024;

    /** 是否为财报分析链路启用专业知识库增强（财报链路已停用，仅保留兼容配置）。 */
    private boolean knowledgeEnabled = false;

    /** 绑定知识库 ID；为空时按 knowledgeName 精确匹配。 */
    private Long knowledgeId;

    /** 绑定知识库名称。 */
    private String knowledgeName = "财报分析";

    /** 知识库最大召回片段数。 */
    private int knowledgeMaxResults = 4;

    /** 注入模型提示词的知识库上下文最大字符数。 */
    private int knowledgeMaxContextChars = 4_000;

    /** 绑定知识库不存在或检索失败时是否阻止财报分析（财报链路已停用）。 */
    private boolean knowledgeRequired = false;
}
