package org.ruoyi.service.financialreport;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import lombok.extern.slf4j.Slf4j;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSink;
import okio.Okio;
import okio.Source;
import org.ruoyi.common.chat.enums.RoleType;
import org.ruoyi.common.chat.domain.vo.chat.ChatModelVo;
import org.ruoyi.common.chat.service.chat.IChatModelService;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.core.service.ConfigService;
import org.ruoyi.common.core.utils.StringUtils;
import org.ruoyi.common.json.utils.JsonUtils;
import org.ruoyi.common.tenant.helper.TenantHelper;
import org.ruoyi.config.FinancialReportAgentProperties;
import org.ruoyi.domain.bo.financialreport.FinancialReportAnalyzeBo;
import org.ruoyi.service.chat.IChatMessageService;
import org.ruoyi.service.chat.PythonModelGateway;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StreamUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import jakarta.annotation.PreDestroy;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * RuoYi 与 Python 财报智能体之间的防腐层。
 *
 * <p>上传、识别、多维分析和报告文件仍由独立 Agent Skill 执行；本服务负责
 * RuoYi 登录态、会话持久化、SSE 转发及错误收口。</p>
 */
@Slf4j
@Service
public class FinancialReportAgentGateway {

    private static final long SSE_TIMEOUT_MS = 1_800_000L;
    private static final String MODEL_NAME = "deepseek-financial-report-agent";

    private final FinancialReportAgentProperties properties;
    private final IChatMessageService chatMessageService;
    private final IChatModelService chatModelService;
    private final PythonModelGateway pythonModelGateway;
    private final FinancialReportResultService resultService;
    private final ConfigService configService;
    private final RestClient restClient;
    private final OkHttpClient agentClient;
    private final String agentBaseUrl;
    private final ExecutorService dimensionExecutor;
    private final Map<SseEmitter, AtomicBoolean> activeEmitters = new ConcurrentHashMap<>();

    public FinancialReportAgentGateway(
        FinancialReportAgentProperties properties,
        IChatMessageService chatMessageService,
        IChatModelService chatModelService,
        PythonModelGateway pythonModelGateway,
        FinancialReportResultService resultService,
        ConfigService configService
    ) {
        this.properties = properties;
        this.chatMessageService = chatMessageService;
        this.chatModelService = chatModelService;
        this.pythonModelGateway = pythonModelGateway;
        this.resultService = resultService;
        this.configService = configService;
        this.agentBaseUrl = trimTrailingSlash(properties.getBaseUrl());
        AtomicInteger workerSequence = new AtomicInteger();
        this.dimensionExecutor = Executors.newFixedThreadPool(
            Math.max(1, properties.getDimensionParallelism()),
            runnable -> {
                Thread thread = new Thread(runnable,
                    "financial-dimension-" + workerSequence.incrementAndGet());
                thread.setDaemon(true);
                return thread;
            }
        );
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.getConnectTimeoutMs());
        requestFactory.setReadTimeout(properties.getReadTimeoutMs());
        this.restClient = RestClient.builder()
            .baseUrl(agentBaseUrl)
            .requestFactory(requestFactory)
            .build();
        this.agentClient = new OkHttpClient.Builder()
            .connectTimeout(properties.getConnectTimeoutMs(), TimeUnit.MILLISECONDS)
            .readTimeout(properties.getReadTimeoutMs(), TimeUnit.MILLISECONDS)
            .writeTimeout(properties.getReadTimeoutMs(), TimeUnit.MILLISECONDS)
            .build();
    }

    @PreDestroy
    void shutdownDimensionExecutor() {
        dimensionExecutor.shutdownNow();
    }

    /** 上传 PDF/Word，并返回 Python Agent Skill 的识别结果。 */
    public Map<String, Object> upload(MultipartFile file, Long sessionId) {
        ensureEnabled();
        validateDocument(file);

        try {
            RequestBody fileBody = streamingDocumentBody(file);
            MultipartBody form = new MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("conversation_id", "ruoyi-" + sessionId)
                .addFormDataPart(
                    "file",
                    Objects.requireNonNullElse(file.getOriginalFilename(), "upload.pdf"),
                    fileBody
                )
                .build();
            Request request = new Request.Builder()
                .url(agentBaseUrl + "/api/documents")
                .post(form)
                .build();

            Map<String, Object> result;
            try (Response response = agentClient.newCall(request).execute()) {
                ResponseBody responseBody = response.body();
                String responseText = responseBody == null ? "" : responseBody.string();
                if (!response.isSuccessful()) {
                    throw new ServiceException(readAgentError(responseText));
                }
                result = JsonUtils.parseObject(
                    responseText,
                    new TypeReference<Map<String, Object>>() { }
                );
            }
            if (result == null) {
                throw new ServiceException("财报智能体未返回文件识别结果");
            }

            return result;
        } catch (ServiceException e) {
            throw e;
        } catch (Exception e) {
            log.error("调用财报智能体上传接口失败", e);
            throw new ServiceException("财报智能体上传处理失败：" + safeMessage(e));
        }
    }

    /** 获取当前会话最近一次完成的通用文档解析结果。 */
    public Map<String, Object> latestDocument(Long sessionId) {
        ensureEnabled();
        try {
            String body = restClient.get()
                .uri(uriBuilder -> uriBuilder.path("/api/documents/latest")
                    .queryParam("conversation_id", "ruoyi-" + sessionId)
                    .build())
                .retrieve()
                .body(String.class);
            Map<String, Object> result = JsonUtils.parseObject(
                Objects.requireNonNullElse(body, "{}"),
                new TypeReference<Map<String, Object>>() { }
            );
            return result == null ? Map.of() : result;
        } catch (Exception e) {
            log.warn("查询会话最近解析文档失败, sessionId={}, reason={}", sessionId, safeMessage(e));
            return Map.of();
        }
    }

    /** 后端权威意图路由；失败或低置信度由 Python 统一降级为 CLARIFY。 */
    public Map<String, Object> classifyIntent(
        String documentId,
        Long sessionId,
        String message,
        String override
    ) {
        ensureEnabled();
        assertDocumentSession(documentId, sessionId);
        String intentModel = StringUtils.defaultIfBlank(
            configService.getConfigValue("financial.report.intentModel"),
            "qwen3.5-27b"
        );
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("upload_id", documentId);
        payload.put("message", message);
        payload.put("model_name", intentModel);
        payload.put("override", StringUtils.defaultString(override));
        try {
            JsonNode node = postAgentJson("/api/documents/intent", payload);
            Map<String, Object> result = JsonUtils.parseObject(
                node.toString(), new TypeReference<Map<String, Object>>() { }
            );
            if (result == null || !result.containsKey("route")) {
                throw new ServiceException("文档意图识别返回格式无效");
            }
            log.info("聊天文档意图路由, sessionId={}, documentId={}, model={}, intent={}, route={}, confidence={}, promptId={}",
                sessionId, documentId, intentModel, result.get("intent"), result.get("route"),
                result.get("confidence"), result.get("prompt_id"));
            return result;
        } catch (ServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new ServiceException("文档意图识别失败：" + safeMessage(e));
        }
    }

    /** 读取上传阶段已经缓存的多模态页面证据，普通问答不再重复解析文件。 */
    public String documentContext(String documentId, Long sessionId, String question) {
        assertDocumentSession(documentId, sessionId);
        try {
            String body = restClient.get()
                .uri(uriBuilder -> uriBuilder
                    .path("/api/documents/{documentId}/context")
                    .queryParam("q", StringUtils.defaultString(question))
                    .build(documentId))
                .retrieve()
                .body(String.class);
            JsonNode node = JsonUtils.parseObject(Objects.requireNonNullElse(body, "{}"), JsonNode.class);
            String context = node == null ? "" : node.path("context").asText("");
            if (StringUtils.isBlank(context)) {
                throw new ServiceException("文档没有可用于问答的解析内容，请重新解析");
            }
            return context;
        } catch (ServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new ServiceException("读取文档解析结果失败：" + safeMessage(e));
        }
    }

    public void deleteDocument(String documentId, Long sessionId) {
        assertDocumentSession(documentId, sessionId);
        try {
            restClient.delete().uri("/api/documents/{documentId}", documentId)
                .retrieve().toBodilessEntity();
        } catch (Exception e) {
            throw new ServiceException("删除解析文档失败：" + safeMessage(e));
        }
    }

    public void assertDocumentSession(String documentId, Long sessionId) {
        Map<String, Object> document = getDocument(documentId);
        String expected = "ruoyi-" + sessionId;
        if (!expected.equals(Objects.toString(document.get("conversation_id"), ""))) {
            throw new ServiceException("文档不存在或不属于当前会话");
        }
    }

    private Map<String, Object> getDocument(String documentId) {
        try {
            String body = restClient.get().uri("/api/documents/{documentId}", documentId)
                .retrieve().body(String.class);
            Map<String, Object> result = JsonUtils.parseObject(
                Objects.requireNonNullElse(body, "{}"),
                new TypeReference<Map<String, Object>>() { }
            );
            if (result == null || result.get("id") == null) {
                throw new ServiceException("文档不存在");
            }
            return result;
        } catch (ServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new ServiceException("查询解析文档失败：" + safeMessage(e));
        }
    }

    /** 获取当前会话最近一次已识别的财报，供后续纯文字追问继续调用 Skill。 */
    public Map<String, Object> latestUpload(Long sessionId) {
        ensureEnabled();
        try {
            String body = restClient.get()
                .uri(uriBuilder -> uriBuilder.path("/api/uploads/latest")
                    .queryParam("conversation_id", "ruoyi-" + sessionId)
                    .build())
                .retrieve()
                .body(String.class);
            Map<String, Object> result = JsonUtils.parseObject(
                Objects.requireNonNullElse(body, "{}"),
                new TypeReference<Map<String, Object>>() { }
            );
            return result == null ? Map.of() : result;
        } catch (Exception e) {
            log.warn("查询会话最近财报失败, sessionId={}, reason={}", sessionId, safeMessage(e));
            return Map.of();
        }
    }

    /**
     * 以已知长度流式发送财报文档。Spring 6 的 JDK HTTP 客户端会对 multipart 使用
     * chunked 编码，而轻量 Python 服务只接受带 Content-Length 的请求；OkHttp
     * 可在不把大文件读入堆内存的前提下计算整个 multipart 长度。
     */
    private static RequestBody streamingDocumentBody(MultipartFile file) {
        return new RequestBody() {
            @Override
            public okhttp3.MediaType contentType() {
                return okhttp3.MediaType.get(documentMediaType(file));
            }

            @Override
            public long contentLength() {
                return file.getSize();
            }

            @Override
            public void writeTo(BufferedSink sink) throws IOException {
                try (Source source = Okio.source(file.getInputStream())) {
                    sink.writeAll(source);
                }
            }
        };
    }

    private static String documentMediaType(MultipartFile file) {
        String fileName = Objects.requireNonNullElse(file.getOriginalFilename(), "")
            .toLowerCase(Locale.ROOT);
        if (fileName.endsWith(".docx")) {
            return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
        }
        if (fileName.endsWith(".doc")) {
            return "application/msword";
        }
        return "application/pdf";
    }

    /** 将 Python 的 stage/token/done/error 事件原样转发到 RuoYi 客户端。 */
    public SseEmitter analyze(FinancialReportAnalyzeBo bo, Long userId) {
        ensureEnabled();
        ChatModelVo selectedModel = resolveModel(bo.getModelName());
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        AtomicBoolean active = new AtomicBoolean(true);
        activeEmitters.put(emitter, active);
        emitter.onCompletion(() -> closeEmitter(emitter));
        emitter.onTimeout(() -> closeEmitter(emitter));
        emitter.onError(error -> closeEmitter(emitter));

        String instruction = normalizeInstruction(bo);
        chatMessageService.saveChatMessage(
            userId, bo.getSessionId(), instruction, RoleType.USER.getName(), selectedModel.getModelName()
        );

        String tenantId = TenantHelper.getTenantId();
        CompletableFuture.runAsync(() -> TenantHelper.dynamic(
            tenantId,
            () -> proxyAnalysisStream(bo, userId, instruction, selectedModel, emitter)
        ));
        return emitter;
    }

    /** 代理下载 Agent 生成的 Markdown 报告。 */
    public ReportDownload download(String reportId) {
        return downloadFromAgent(reportId, false);
    }

    /** 代理下载 Agent 排版生成的 PDF 报告。 */
    public ReportDownload downloadPdf(String reportId) {
        return downloadFromAgent(reportId, true);
    }

    private ReportDownload downloadFromAgent(String reportId, boolean pdf) {
        ensureEnabled();
        try {
            ResponseEntity<byte[]> response = restClient.get()
                .uri(pdf ? "/api/reports/{reportId}/download/pdf" : "/api/reports/{reportId}/download", reportId)
                .retrieve()
                .onStatus(status -> status.isError(), (request, upstream) -> {
                    throw new ServiceException(readAgentError(upstream.getBody()));
                })
                .toEntity(byte[].class);
            String contentType = response.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE);
            String disposition = response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION);
            return new ReportDownload(
                Objects.requireNonNullElse(response.getBody(), new byte[0]),
                contentType == null ? (pdf ? "application/pdf" : "text/markdown; charset=utf-8") : contentType,
                disposition == null
                    ? (pdf ? "attachment; filename=financial-analysis.pdf" : "attachment; filename=financial-analysis.md")
                    : disposition
            );
        } catch (ServiceException e) {
            throw e;
        } catch (Exception e) {
            log.error("下载财报分析报告失败, reportId={}", reportId, e);
            throw new ServiceException("下载财报分析报告失败：" + safeMessage(e));
        }
    }

    private void proxyAnalysisStream(
        FinancialReportAnalyzeBo bo,
        Long userId,
        String instruction,
        ChatModelVo selectedModel,
        SseEmitter emitter
    ) {
        long analysisStartedAt = System.currentTimeMillis();
        try {
            sendRequiredEvent(emitter, "stage", Map.of(
                "type", "stage", "key", "recognize", "label", "已确认财报类型与文件边界"
            ));
            Map<String, Object> preparePayload = new LinkedHashMap<>();
            preparePayload.put("upload_id", bo.getUploadId());
            preparePayload.put("instruction", instruction);
            JsonNode preparation = postAgentJson("/api/analyze/prepare", preparePayload);
            JsonNode taskNodes = preparation.path("analysis_tasks");
            if (!taskNodes.isArray() || taskNodes.isEmpty()) {
                throw new ServiceException("财报智能体未返回有效的分维度分析任务");
            }

            JsonNode metadataNode = preparation.path("metadata");
            int taskCount = taskNodes.size();
            int dimensionSkillCount = metadataNode.path("agent_skills").isArray()
                ? metadataNode.path("agent_skills").size() : 0;
            if (dimensionSkillCount > 0 && taskCount != dimensionSkillCount) {
                throw new ServiceException("财报智能体返回的分析任务与 Agent Skill 数量不一致");
            }
            int maxTaskPages = 0;
            for (JsonNode taskNode : taskNodes) {
                if (taskNode.path("selected_pages").isArray()) {
                    maxTaskPages = Math.max(maxTaskPages, taskNode.path("selected_pages").size());
                }
            }
            sendRequiredEvent(emitter, "stage", Map.of(
                "type", "stage", "key", "evidence",
                "label", "已生成 " + taskCount + " 个分维度证据包，每个最多 " + maxTaskPages + " 页"
            ));
            if (dimensionSkillCount > 0) {
                sendRequiredEvent(emitter, "stage", Map.of(
                    "type", "stage", "key", "skills",
                    "label", "已加载 " + dimensionSkillCount + " 个独立财报分析 Agent Skill"
                ));
            }
            sendRequiredEvent(emitter, "stage", Map.of(
                "type", "stage", "key", "reason",
                "label", selectedModel.getModelName() + " 正在执行 " + taskCount + " 维财务与业务分析"
            ));

            List<DimensionTask> tasks = toDimensionTasks(taskNodes, taskCount);
            // 财报分析不再绑定或召回知识库，只使用上传财报证据、Prompt 与 Agent Skill。
            // 已停用的旧绑定入口：knowledgeBinder.bind(tasks.get(0).messages(), instruction, bo.getFileName());
            int promptChars = tasks.stream().mapToInt(task -> task.messages().stream()
                .mapToInt(message -> message.toString().length()).sum()).sum();
            int maxTaskPromptChars = tasks.stream().mapToInt(task -> task.messages().stream()
                .mapToInt(message -> message.toString().length()).sum()).max().orElse(0);
            log.info("财报分维度调用所选模型, model={}, provider={}, host={}, 任务数={}, 总字符数={}, 单任务最大字符数={}, knowledgeEnabled=false",
                selectedModel.getModelName(), selectedModel.getProviderCode(), selectedModel.getApiHost(),
                tasks.size(), promptChars, maxTaskPromptChars);
            org.ruoyi.common.chat.domain.dto.request.ChatRequest chatRequest =
                new org.ruoyi.common.chat.domain.dto.request.ChatRequest();
            chatRequest.setModel(selectedModel.getModelName());
            chatRequest.setContent(instruction);
            chatRequest.setSessionId(bo.getSessionId());
            chatRequest.setEnableThinking(false);
            StringBuilder report = new StringBuilder(32_768);
            Map<String, Object> usage = new LinkedHashMap<>();
            List<Map<String, Object>> dimensionWarnings = new ArrayList<>();

            // 编排清单中的第一个 Skill 先流式返回，用户无需等待全部维度。
            DimensionTask firstTask = tasks.get(0);
            sendRequiredEvent(emitter, "stage", Map.of(
                "type", "stage", "key", "dimension_1",
                "label", "正在生成 1/" + taskCount + " " + firstTask.title()
            ));
            ChatResponse firstResponse = streamReportWithRetry(
                selectedModel, chatRequest, firstTask.messages(), emitter, report
            );
            appendResponseFallback(firstResponse, report, emitter);
            mergeUsage(usage, readUsage(firstResponse));

            if (taskCount > 1) {
                sendRequiredEvent(emitter, "stage", Map.of(
                    "type", "stage", "key", "parallel",
                    "label", firstTask.title() + "已返回，其余 " + (taskCount - 1) + " 个 Skill 正在并行分析"
                ));
            }
            String tenantId = TenantHelper.getTenantId();
            List<CompletableFuture<DimensionResult>> futures = tasks.subList(1, tasks.size()).stream()
                .map(task -> CompletableFuture.supplyAsync(
                    () -> TenantHelper.dynamic(tenantId,
                        () -> runDimensionTask(selectedModel, task)),
                    dimensionExecutor
                ))
                .toList();
            try {
                for (int i = 0; i < futures.size(); i++) {
                    DimensionResult result = awaitDimension(futures.get(i), tasks.get(i + 1), emitter);
                    String section = "\n\n" + result.content().trim();
                    report.append(section);
                    sendRequiredEvent(emitter, "token", Map.of("type", "token", "content", section));
                    mergeUsage(usage, result.usage());
                    if (result.degraded()) {
                        dimensionWarnings.add(Map.of(
                            "order", result.order(),
                            "title", result.title(),
                            "message", result.errorMessage()
                        ));
                    }
                    sendRequiredEvent(emitter, "stage", Map.of(
                        "type", "stage",
                        "key", "dimension_" + result.order(),
                        "label", result.degraded()
                            ? result.order() + "/" + taskCount + " " + result.title() + "调用异常，已保留占位并继续"
                            : "已完成 " + result.order() + "/" + taskCount + " " + result.title()
                    ));
                }
            } finally {
                futures.stream().filter(future -> !future.isDone())
                    .forEach(future -> future.cancel(true));
            }
            String content = report.toString().trim();
            if (content.isEmpty()) {
                throw new ServiceException("所选模型未返回可用的财报分析内容");
            }

            Map<String, Object> finalizePayload = new LinkedHashMap<>();
            finalizePayload.put("upload_id", bo.getUploadId());
            finalizePayload.put("instruction", instruction);
            finalizePayload.put("content", content);
            finalizePayload.put("model", selectedModel.getModelName());
            finalizePayload.put("usage", usage);
            Map<String, Object> reportMetadata = JsonUtils.parseObject(
                metadataNode.toString(), new TypeReference<Map<String, Object>>() { }
            );
            if (reportMetadata == null) {
                reportMetadata = new LinkedHashMap<>();
            }
            reportMetadata.put("knowledge_base", Map.of(
                "enabled", false,
                "bound", false,
                "hit_count", 0,
                "context_chars", 0,
                "message", "财报分析已停用知识库"
            ));
            reportMetadata.put("partial", !dimensionWarnings.isEmpty());
            reportMetadata.put("total_tokens", ((Number) usage.getOrDefault("total_tokens", 0)).longValue());
            reportMetadata.put("duration_ms", System.currentTimeMillis() - analysisStartedAt);
            reportMetadata.put("dimension_warnings", dimensionWarnings);
            finalizePayload.put("metadata", reportMetadata);
            JsonNode done = postAgentJson("/api/analyze/finalize", finalizePayload);
            if (done instanceof ObjectNode doneObject) {
                doneObject.put("dimension_count", taskCount);
                doneObject.put("analysis_title", taskCount == 1
                    ? firstTask.title() + "专项分析"
                    : taskCount + "维分析报告");
            }
            try {
                resultService.saveGeneratedResult(
                    bo,
                    userId,
                    selectedModel.getModelName(),
                    content,
                    done.path("report_id").asText(""),
                    reportMetadata
                );
            } catch (Exception archiveError) {
                // 归档失败不能抹掉已经由模型生成并保存到 Python 服务的报告。
                log.error("财报报告已生成，但后台结果归档失败, uploadId={}, reportId={}",
                    bo.getUploadId(), done.path("report_id").asText(""), archiveError);
            }
            sendRequiredEvent(emitter, "done", done);
            chatMessageService.saveChatMessage(
                userId, bo.getSessionId(), content, RoleType.ASSISTANT.getName(), selectedModel.getModelName()
            );
            completeEmitter(emitter);
        } catch (ClientDisconnectedException ignored) {
            closeEmitter(emitter);
        } catch (Exception e) {
            log.error("财报流式分析失败, uploadId={}", bo.getUploadId(), e);
            sendEvent(emitter, "error", JsonUtils.toJsonString(Map.of("message", publicMessage(e))));
            completeEmitter(emitter);
        }
    }

    private JsonNode postAgentJson(String path, Object payload) throws IOException {
        Request request = new Request.Builder()
            .url(agentBaseUrl + path)
            .addHeader("Accept", "application/json")
            .post(RequestBody.create(
                JsonUtils.toJsonString(payload),
                okhttp3.MediaType.get("application/json; charset=utf-8")
            ))
            .build();
        try (Response response = agentClient.newCall(request).execute()) {
            ResponseBody body = response.body();
            String responseText = body == null ? "" : body.string();
            if (!response.isSuccessful()) {
                throw new ServiceException(readAgentError(responseText));
            }
            JsonNode node = JsonUtils.parseObject(responseText, JsonNode.class);
            if (node == null || node.isNull()) {
                throw new ServiceException("财报智能体返回了空响应");
            }
            return node;
        }
    }

    private List<ChatMessage> toChatMessages(JsonNode messageNodes) {
        List<ChatMessage> messages = new ArrayList<>();
        for (JsonNode node : messageNodes) {
            String content = node.path("content").asText("").trim();
            if (content.isEmpty()) {
                continue;
            }
            if ("system".equalsIgnoreCase(node.path("role").asText())) {
                messages.add(SystemMessage.from(content));
            } else {
                messages.add(UserMessage.from(content));
            }
        }
        if (messages.isEmpty()) {
            throw new ServiceException("财报智能体未返回有效的分析提示词");
        }
        return messages;
    }

    private List<DimensionTask> toDimensionTasks(JsonNode taskNodes, int expectedCount) {
        List<DimensionTask> tasks = new ArrayList<>();
        for (JsonNode taskNode : taskNodes) {
            int order = taskNode.path("order").asInt(0);
            String id = taskNode.path("id").asText("").trim();
            String title = taskNode.path("title").asText("").trim();
            List<ChatMessage> messages = toChatMessages(taskNode.path("messages"));
            if (order < 1 || order > expectedCount || id.isEmpty() || title.isEmpty()) {
                throw new ServiceException("财报维度任务定义不完整");
            }
            tasks.add(new DimensionTask(id, title, order, messages));
        }
        tasks.sort(Comparator.comparingInt(DimensionTask::order));
        for (int index = 0; index < tasks.size(); index++) {
            if (tasks.get(index).order() != index + 1) {
                throw new ServiceException("财报维度任务顺序不完整");
            }
        }
        return tasks;
    }

    private DimensionResult runDimensionTask(ChatModelVo selectedModel, DimensionTask task) {
        long startedAt = System.nanoTime();
        int promptChars = task.messages().stream()
            .mapToInt(message -> message.toString().length()).sum();
        log.info("财报维度分析开始, order={}, title={}, model={}, promptChars={}",
            task.order(), task.title(), selectedModel.getModelName(), promptChars);
        ServiceException lastError = null;
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                DimensionResult result = streamDimensionTask(selectedModel, task);
                log.info("财报维度分析完成, order={}, title={}, outputChars={}, attempt={}, durationMs={}",
                    task.order(), task.title(), result.content().length(), attempt,
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt));
                return result;
            } catch (ClientDisconnectedException disconnected) {
                throw disconnected;
            } catch (ServiceException e) {
                lastError = e;
                if (Thread.currentThread().isInterrupted()) {
                    throw new ClientDisconnectedException();
                }
                if (attempt < 2) {
                    log.warn("财报维度分析未得到正文，准备自动重试, order={}, title={}, model={}, reason={}",
                        task.order(), task.title(), selectedModel.getModelName(), safeMessage(e));
                    waitBeforeRetry();
                }
            }
        }
        String reason = lastError == null ? "模型未返回可用正文" : safeMessage(lastError);
        log.error("财报维度分析连续两次失败，使用降级段落继续生成报告, order={}, title={}, model={}, reason={}",
            task.order(), task.title(), selectedModel.getModelName(), reason);
        return degradedDimensionResult(task, reason);
    }

    /**
     * 子维度也使用流式协议采集正文。DeepSeek 的同步兼容接口可能只返回思考字段，
     * 导致 aiMessage.text() 为空；流式接口显式关闭思考输出后可稳定获得正文 token。
     */
    private DimensionResult streamDimensionTask(ChatModelVo selectedModel, DimensionTask task) {
        org.ruoyi.common.chat.domain.dto.request.ChatRequest request =
            new org.ruoyi.common.chat.domain.dto.request.ChatRequest();
        request.setModel(selectedModel.getModelName());
        request.setContent(task.title());
        request.setEnableThinking(false);

        CompletableFuture<ChatResponse> responseFuture = new CompletableFuture<>();
        StringBuilder content = new StringBuilder(8_192);
        StreamingChatResponseHandler handler = new StreamingChatResponseHandler() {
            @Override
            public void onPartialResponse(String partialResponse) {
                if (partialResponse != null && !partialResponse.isEmpty() && !responseFuture.isDone()) {
                    content.append(partialResponse);
                }
            }

            @Override
            public void onCompleteResponse(ChatResponse completeResponse) {
                responseFuture.complete(completeResponse);
            }

            @Override
            public void onError(Throwable error) {
                responseFuture.completeExceptionally(error);
            }
        };
        try {
            pythonModelGateway.stream(
                selectedModel.getModelName(), task.messages(), false,
                Math.max(1_000, properties.getDimensionMaxOutputTokens()), 0.0, handler
            );
        } catch (Throwable error) {
            responseFuture.completeExceptionally(error);
        }

        ChatResponse response;
        try {
            response = responseFuture.get(
                dimensionAttemptTimeoutMs(), TimeUnit.MILLISECONDS
            );
        } catch (TimeoutException e) {
            responseFuture.completeExceptionally(e);
            throw new ServiceException(task.title() + "分析超时");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            responseFuture.completeExceptionally(e);
            throw new ClientDisconnectedException();
        } catch (ExecutionException e) {
            throw new ServiceException(task.title() + "分析失败：" + describeCause(e.getCause()));
        }

        String text = content.toString().trim();
        if (text.isEmpty() && response != null && response.aiMessage() != null) {
            text = Objects.toString(response.aiMessage().text(), "").trim();
        }
        if (text.isEmpty()) {
            throw new ServiceException(task.title() + "未生成可用内容");
        }
        return new DimensionResult(
            task.title(), task.order(), text, readUsage(response), false, ""
        );
    }

    private static DimensionResult degradedDimensionResult(DimensionTask task, String reason) {
        String[] numerals = {"", "一", "二", "三", "四", "五", "六", "七", "八", "九"};
        String numeral = task.order() < numerals.length
            ? numerals[task.order()] : String.valueOf(task.order());
        String content = "## " + numeral + "、" + task.title() + "\n\n"
            + "> 本维度模型连续两次未返回有效正文，系统已继续生成其余维度；"
            + "请结合原财报复核，或稍后重新分析该维度。";
        return new DimensionResult(
            task.title(), task.order(), content, Map.of(), true, reason
        );
    }

    private long dimensionAttemptTimeoutMs() {
        long totalTimeoutMs = Math.max(20_000L, properties.getDimensionTimeoutMs());
        return Math.max(10_000L, (totalTimeoutMs - 2_000L) / 2L);
    }

    private DimensionResult awaitDimension(
        CompletableFuture<DimensionResult> future,
        DimensionTask task,
        SseEmitter emitter
    ) {
        long timeoutMs = Math.max(10_000L, properties.getDimensionTimeoutMs());
        long intervalMs = Math.max(1_000L, Math.min(properties.getProgressIntervalMs(), timeoutMs));
        long startedAt = System.nanoTime();
        long deadline = startedAt + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        while (true) {
            long remainingNanos = deadline - System.nanoTime();
            if (remainingNanos <= 0) {
                future.cancel(true);
                log.error("财报维度等待超时，使用降级段落继续生成报告, order={}, title={}",
                    task.order(), task.title());
                return degradedDimensionResult(task, "分析超时");
            }
            long waitMs = Math.max(1L, Math.min(
                intervalMs, TimeUnit.NANOSECONDS.toMillis(remainingNanos)
            ));
            try {
                return future.get(waitMs, TimeUnit.MILLISECONDS);
            } catch (TimeoutException ignored) {
                long elapsedSeconds = Math.max(1L,
                    TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - startedAt));
                sendRequiredEvent(emitter, "stage", Map.of(
                    "type", "stage",
                    "key", "parallel",
                    "label", "正在并行生成其余维度，等待“" + task.title()
                        + "”已 " + elapsedSeconds + " 秒"
                ));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ServiceException("财报分析任务已中断");
            } catch (ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof ClientDisconnectedException disconnected) {
                    throw disconnected;
                }
                if (cause instanceof ServiceException serviceException) {
                    log.error("财报维度任务异常，使用降级段落继续生成报告, order={}, title={}, reason={}",
                        task.order(), task.title(), safeMessage(serviceException));
                    return degradedDimensionResult(task, safeMessage(serviceException));
                }
                String reason = task.title() + "分析失败：" + describeCause(cause);
                log.error("财报维度任务异常，使用降级段落继续生成报告, order={}, title={}, reason={}",
                    task.order(), task.title(), reason);
                return degradedDimensionResult(task, reason);
            }
        }
    }

    private void appendResponseFallback(
        ChatResponse response,
        StringBuilder report,
        SseEmitter emitter
    ) {
        if (!report.isEmpty() || response == null || response.aiMessage() == null) {
            return;
        }
        String content = Objects.toString(response.aiMessage().text(), "").trim();
        if (!content.isEmpty()) {
            report.append(content);
            sendRequiredEvent(emitter, "token", Map.of("type", "token", "content", content));
        }
    }

    private static void mergeUsage(Map<String, Object> total, Map<String, Object> addition) {
        for (String key : List.of("prompt_tokens", "completion_tokens", "total_tokens")) {
            Number current = total.get(key) instanceof Number number ? number : 0;
            Number added = addition.get(key) instanceof Number number ? number : 0;
            total.put(key, current.longValue() + added.longValue());
        }
    }

    /**
     * 模型在首个 token 前遇到瞬时网络错误时安全重试一次。已经输出任何 token 后不重试，
     * 避免把同一份报告的开头重复发送给前端。
     */
    private ChatResponse streamReportWithRetry(
        ChatModelVo selectedModel,
        org.ruoyi.common.chat.domain.dto.request.ChatRequest chatRequest,
        List<ChatMessage> messages,
        SseEmitter emitter,
        StringBuilder report
    ) {
        for (int attempt = 1; attempt <= 2; attempt++) {
            int reportLengthBeforeAttempt = report.length();
            CompletableFuture<ChatResponse> modelFuture = new CompletableFuture<>();
            CompletableFuture<Void> firstResponseFuture = new CompletableFuture<>();
            StreamingChatResponseHandler handler = new StreamingChatResponseHandler() {
                @Override
                public void onPartialResponse(String partialResponse) {
                    if (partialResponse == null || partialResponse.isEmpty() || modelFuture.isDone()) {
                        return;
                    }
                    firstResponseFuture.complete(null);
                    report.append(partialResponse);
                    if (!sendEvent(emitter, "token", JsonUtils.toJsonString(Map.of(
                        "type", "token", "content", partialResponse
                    )))) {
                        modelFuture.completeExceptionally(new ClientDisconnectedException());
                    }
                }

                @Override
                public void onCompleteResponse(ChatResponse completeResponse) {
                    firstResponseFuture.complete(null);
                    modelFuture.complete(completeResponse);
                }

                @Override
                public void onError(Throwable error) {
                    firstResponseFuture.completeExceptionally(error);
                    modelFuture.completeExceptionally(error);
                }
            };
            try {
                pythonModelGateway.stream(
                    selectedModel.getModelName(), messages, false,
                    Math.max(1_000, properties.getDimensionMaxOutputTokens()), 0.0, handler
                );
            } catch (Throwable error) {
                firstResponseFuture.completeExceptionally(error);
                modelFuture.completeExceptionally(error);
            }

            try {
                awaitFirstModelResponse(
                    firstResponseFuture, modelFuture, emitter, selectedModel.getModelName()
                );
                return awaitModel(modelFuture);
            } catch (ModelInvocationException e) {
                boolean noContentSent = report.length() == reportLengthBeforeAttempt;
                if (attempt == 1 && noContentSent && isRetryableConnectionFailure(e.getCause())) {
                    log.warn("所选模型首次连接失败，准备重试, model={}, host={}, reason={}",
                        selectedModel.getModelName(), selectedModel.getApiHost(), describeCause(e.getCause()));
                    sendRequiredEvent(emitter, "stage", Map.of(
                        "type", "stage", "key", "retry", "label", "模型连接波动，正在自动重试"
                    ));
                    waitBeforeRetry();
                    continue;
                }
                String prefix = noContentSent ? "所选模型调用失败：" : "报告生成过程中连接中断：";
                throw new ServiceException(prefix + describeCause(e.getCause()));
            }
        }
        throw new ServiceException("所选模型调用失败，请稍后重试");
    }

    /**
     * 大型财报在模型生成首个 token 前可能需要较长的 prefill 时间。
     * 定期发送 stage 事件，既让用户看到真实进度，也避免代理层将 SSE 误判为空闲连接。
     */
    private void awaitFirstModelResponse(
        CompletableFuture<Void> firstResponseFuture,
        CompletableFuture<ChatResponse> modelFuture,
        SseEmitter emitter,
        String modelName
    ) {
        long timeoutMs = Math.max(1_000L, properties.getFirstTokenTimeoutMs());
        long intervalMs = Math.max(1_000L, Math.min(properties.getProgressIntervalMs(), timeoutMs));
        long startedAt = System.nanoTime();
        long deadline = startedAt + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        while (true) {
            long remainingNanos = deadline - System.nanoTime();
            if (remainingNanos <= 0) {
                ServiceException timeout = new ServiceException(
                    "所选模型首段响应等待超过 " + Math.max(1L, timeoutMs / 1_000L)
                        + " 秒，请稍后重试或切换模型"
                );
                modelFuture.completeExceptionally(timeout);
                throw timeout;
            }
            long waitMs = Math.max(1L, Math.min(
                intervalMs, TimeUnit.NANOSECONDS.toMillis(remainingNanos)
            ));
            try {
                firstResponseFuture.get(waitMs, TimeUnit.MILLISECONDS);
                return;
            } catch (TimeoutException ignored) {
                long elapsedSeconds = Math.max(1L,
                    TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - startedAt));
                try {
                    sendRequiredEvent(emitter, "stage", Map.of(
                        "type", "stage",
                        "key", "model_wait",
                        "label", modelName + " 正在读取证据并生成报告，已等待 " + elapsedSeconds + " 秒"
                    ));
                } catch (ClientDisconnectedException disconnected) {
                    modelFuture.completeExceptionally(disconnected);
                    throw disconnected;
                }
            } catch (ExecutionException ignored) {
                // 交由 awaitModel 统一映射供应商异常。
                return;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                modelFuture.completeExceptionally(e);
                throw new ServiceException("财报分析任务已中断");
            }
        }
    }

    private ChatResponse awaitModel(CompletableFuture<ChatResponse> future) {
        try {
            return future.get(properties.getReadTimeoutMs(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new ServiceException("所选模型分析超时，请稍后重试");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ServiceException("财报分析任务已中断");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof ClientDisconnectedException disconnected) {
                throw disconnected;
            }
            throw new ModelInvocationException(cause);
        }
    }

    private static boolean isRetryableConnectionFailure(Throwable error) {
        Throwable root = rootCause(error);
        return root instanceof ConnectException
            || root instanceof SocketTimeoutException
            || root instanceof HttpTimeoutException
            || root instanceof UnknownHostException;
    }

    private static void waitBeforeRetry() {
        try {
            Thread.sleep(800L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ServiceException("财报分析任务已中断");
        }
    }

    private static String describeCause(Throwable error) {
        Throwable root = rootCause(error);
        String message = root.getMessage();
        return message == null || message.isBlank()
            ? root.getClass().getSimpleName()
            : root.getClass().getSimpleName() + "（" + message + "）";
    }

    private static Throwable rootCause(Throwable error) {
        Throwable current = error == null ? new IllegalStateException("未知模型错误") : error;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }

    private Map<String, Object> readUsage(ChatResponse response) {
        Map<String, Object> usage = new LinkedHashMap<>();
        if (response == null || response.metadata() == null || response.metadata().tokenUsage() == null) {
            return usage;
        }
        var tokenUsage = response.metadata().tokenUsage();
        usage.put("prompt_tokens", tokenUsage.inputTokenCount());
        usage.put("completion_tokens", tokenUsage.outputTokenCount());
        usage.put("total_tokens", tokenUsage.totalTokenCount());
        return usage;
    }

    private void sendRequiredEvent(SseEmitter emitter, String eventName, Object data) {
        String json = data instanceof String string ? string : JsonUtils.toJsonString(data);
        if (!sendEvent(emitter, eventName, json)) {
            throw new ClientDisconnectedException();
        }
    }

    private ChatModelVo resolveModel(String modelName) {
        if (modelName == null || modelName.isBlank()) {
            throw new ServiceException("请先在聊天框选择一个可用模型");
        }
        ChatModelVo selected = chatModelService.selectModelByName(modelName.trim());
        if (selected == null) {
            throw new ServiceException("所选模型不存在或已停用：" + modelName.trim());
        }
        if (selected.getProviderCode() == null || selected.getProviderCode().isBlank()) {
            throw new ServiceException("所选模型未配置供应商：" + selected.getModelName());
        }
        if (selected.getApiHost() == null || selected.getApiHost().isBlank()) {
            throw new ServiceException("所选模型未配置请求地址：" + selected.getModelName());
        }
        if (selected.getApiKey() == null || selected.getApiKey().isBlank()) {
            throw new ServiceException("所选模型未配置 API Key：" + selected.getModelName());
        }
        return selected;
    }

    private void forwardEvents(
        BufferedReader reader,
        SseEmitter emitter,
        StringBuilder report,
        String[] model,
        boolean[] done
    ) throws IOException {
        String eventName = "message";
        StringBuilder data = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            if (line.isEmpty()) {
                if (!data.isEmpty()) {
                    String json = data.toString();
                    inspectEvent(eventName, json, report, model, done);
                    if (!sendEvent(emitter, eventName, json)) {
                        throw new ClientDisconnectedException();
                    }
                }
                eventName = "message";
                data.setLength(0);
                continue;
            }
            if (line.startsWith(":")) {
                continue;
            }
            if (line.startsWith("event:")) {
                eventName = line.substring(6).trim();
            } else if (line.startsWith("data:")) {
                if (!data.isEmpty()) {
                    data.append('\n');
                }
                data.append(line.substring(5).trim());
            }
        }
        if (!data.isEmpty()) {
            String json = data.toString();
            inspectEvent(eventName, json, report, model, done);
            sendEvent(emitter, eventName, json);
        }
    }

    private void inspectEvent(
        String eventName,
        String data,
        StringBuilder report,
        String[] model,
        boolean[] done
    ) {
        try {
            JsonNode node = JsonUtils.parseObject(data, JsonNode.class);
            if ("token".equals(eventName) && node != null && node.has("content")) {
                report.append(node.get("content").asText(""));
            } else if ("done".equals(eventName) && node != null) {
                done[0] = true;
                if (node.hasNonNull("model")) {
                    model[0] = node.get("model").asText(MODEL_NAME);
                }
            }
        } catch (RuntimeException e) {
            log.debug("忽略无法解析的财报 SSE 事件: {}", eventName);
        }
    }

    private void validateDocument(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ServiceException("请选择需要分析的 PDF 或 Word 文件");
        }
        if (file.getSize() > properties.getMaxFileBytes()) {
            throw new ServiceException("财报文件不能超过 100MB");
        }
        String fileName = Objects.requireNonNullElse(file.getOriginalFilename(), "")
            .toLowerCase(Locale.ROOT);
        if (!fileName.endsWith(".pdf") && !fileName.endsWith(".doc") && !fileName.endsWith(".docx")) {
            throw new ServiceException("AI 财报分析仅支持 PDF、DOC 和 DOCX 文件");
        }
    }

    private String normalizeInstruction(FinancialReportAnalyzeBo bo) {
        String instruction = bo.getInstruction() == null ? "" : bo.getInstruction().trim();
        if (!instruction.isEmpty()) {
            return instruction;
        }
        String fileName = bo.getFileName() == null ? "上传的财报文档" : bo.getFileName();
        return "请按产业基金 GP 多维框架分析财报：" + fileName;
    }

    private void ensureEnabled() {
        if (!properties.isEnabled()) {
            throw new ServiceException("AI 财报分析功能未启用");
        }
    }

    private boolean sendEvent(SseEmitter emitter, String eventName, String data) {
        AtomicBoolean active = activeEmitters.get(emitter);
        if (active == null || !active.get()) {
            return false;
        }
        try {
            emitter.send(SseEmitter.event().name(eventName).data(data));
            return true;
        } catch (IOException | IllegalStateException e) {
            closeEmitter(emitter);
            return false;
        }
    }

    private void closeEmitter(SseEmitter emitter) {
        AtomicBoolean active = activeEmitters.remove(emitter);
        if (active != null) {
            active.set(false);
        }
    }

    private void completeEmitter(SseEmitter emitter) {
        AtomicBoolean active = activeEmitters.get(emitter);
        if (active == null || !active.compareAndSet(true, false)) {
            return;
        }
        activeEmitters.remove(emitter);
        try {
            emitter.complete();
        } catch (IllegalStateException ignored) {
            // 客户端已关闭。
        }
    }

    private static String readAgentError(java.io.InputStream input) throws IOException {
        String body = StreamUtils.copyToString(input, StandardCharsets.UTF_8);
        return readAgentError(body);
    }

    private static String readAgentError(String body) {
        try {
            JsonNode node = JsonUtils.parseObject(body, JsonNode.class);
            if (node != null && node.hasNonNull("error")) {
                return node.get("error").asText();
            }
        } catch (RuntimeException ignored) {
            // 使用原始响应文本。
        }
        return body.isBlank() ? "财报智能体调用失败" : body;
    }

    private static String trimTrailingSlash(String value) {
        String url = value == null ? "" : value.trim();
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return url;
    }

    private static String safeMessage(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private static String safeMessage(Throwable e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private static String publicMessage(Exception e) {
        if (e instanceof ServiceException) {
            return safeMessage(e);
        }
        return "财报分析失败，请确认 Python 智能体和所选模型配置正常：" + safeMessage(e);
    }

    public record ReportDownload(byte[] body, String contentType, String contentDisposition) { }

    private record DimensionTask(
        String id,
        String title,
        int order,
        List<ChatMessage> messages
    ) { }

    private record DimensionResult(
        String title,
        int order,
        String content,
        Map<String, Object> usage,
        boolean degraded,
        String errorMessage
    ) { }

    private static final class ClientDisconnectedException extends RuntimeException { }

    private static final class ModelInvocationException extends RuntimeException {
        private ModelInvocationException(Throwable cause) {
            super(cause);
        }
    }
}
