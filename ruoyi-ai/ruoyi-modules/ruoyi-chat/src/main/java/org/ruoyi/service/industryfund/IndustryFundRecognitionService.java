package org.ruoyi.service.industryfund;

import com.baomidou.lock.annotation.Lock4j;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.core.io.JsonEOFException;
import dev.langchain4j.model.chat.ChatModel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.ruoyi.common.chat.domain.vo.chat.ChatModelVo;
import org.ruoyi.common.chat.service.chat.IChatModelService;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.core.service.ConfigService;
import org.ruoyi.common.core.utils.SpringUtils;
import org.ruoyi.common.core.utils.StringUtils;
import org.ruoyi.common.json.utils.JsonUtils;
import org.ruoyi.common.trace.config.TraceProperties;
import org.ruoyi.common.trace.constant.TraceConstants;
import org.ruoyi.common.trace.core.TraceContext;
import org.ruoyi.common.trace.core.TraceNodeTemplate;
import org.ruoyi.common.trace.core.TraceScope;
import org.ruoyi.common.trace.domain.TraceRun;
import org.ruoyi.common.trace.service.TraceRecordService;
import org.ruoyi.common.trace.util.TracePayloadUtils;
import org.ruoyi.common.satoken.utils.LoginHelper;
import org.ruoyi.argtrace.RagTraceNodeTypes;
import org.ruoyi.domain.entity.industryfund.IndustryFundDraft;
import org.ruoyi.domain.entity.industryfund.IndustryFundFieldSuggestion;
import org.ruoyi.domain.entity.industryfund.IndustryFundMaterial;
import org.ruoyi.domain.entity.industryfund.IndustryFundRecognitionTask;
import org.ruoyi.domain.vo.agent.AgentVo;
import org.ruoyi.domain.vo.industryfund.IndustryFundFieldSuggestionVo;
import org.ruoyi.domain.vo.industryfund.IndustryFundRecognitionTaskVo;
import org.ruoyi.domain.vo.knowledge.KnowledgeRetrievalVo;
import org.ruoyi.factory.ChatServiceFactory;
import org.ruoyi.mapper.industryfund.IndustryFundFieldSuggestionMapper;
import org.ruoyi.mapper.industryfund.IndustryFundMaterialMapper;
import org.ruoyi.mapper.industryfund.IndustryFundRecognitionTaskMapper;
import org.ruoyi.service.agent.IAgentService;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import javax.net.ssl.SSLException;
import java.io.EOFException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class IndustryFundRecognitionService {
    private static final int LLM_NETWORK_MAX_ATTEMPTS = 3;
    private static final long STALE_TASK_MILLIS = TimeUnit.MINUTES.toMillis(20);
    private static final List<String> ACTIVE_TASK_STATUSES = List.of("WAITING", "RETRIEVING", "RUNNING");
    private final IndustryFundDraftService draftService;
    private final IndustryFundMaterialMapper materialMapper;
    private final IndustryFundRecognitionTaskMapper taskMapper;
    private final IndustryFundFieldSuggestionMapper suggestionMapper;
    private final ConfigService configService;
    private final IAgentService agentService;
    private final IChatModelService chatModelService;
    private final ChatServiceFactory chatServiceFactory;
    private final IndustryFundFieldValidator fieldValidator;
    private final IndustryFundSkillService skillService;
    private final IndustryFundSkillToolExecutor skillToolExecutor;
    private final IndustryFundPromptService promptService;
    private final TraceRecordService traceRecordService;
    private final TraceProperties traceProperties;
    private final Map<String, ChatModel> extractionModelCache = new ConcurrentHashMap<>();
    private final Map<Long, Set<SseEmitter>> taskEmitters = new ConcurrentHashMap<>();
    private final Map<Long, AtomicInteger> taskRetryCounters = new ConcurrentHashMap<>();

    @Lock4j(name = "industry-fund-recognition", keys = {"#draftId"}, acquireTimeout = 3000, expire = 30000)
    public Long start(Long draftId) {
        IndustryFundDraft draft = draftService.requireDraft(draftId);
        IndustryFundRecognitionTask activeTask = findLatestActiveTask(draftId);
        if (activeTask != null) {
            if (!isStale(activeTask)) {
                throw new ServiceException("当前填单正在识别中，请等待完成或先停止识别");
            }
            failStaleTask(activeTask);
        }
        List<IndustryFundMaterial> materials = materialMapper.selectList(Wrappers.<IndustryFundMaterial>lambdaQuery()
            .eq(IndustryFundMaterial::getDraftId, draftId));
        if (materials.isEmpty()) throw new ServiceException("请先上传项目材料");
        if (materials.stream().anyMatch(item -> !"COMPLETED".equals(item.getParseStatus()))) {
            throw new ServiceException("请等待所有项目材料解析完成");
        }
        if (materials.stream().anyMatch(item -> StringUtils.isBlank(item.getParsedContent()))) {
            throw new ServiceException("项目材料尚未完成直读解析，请点击重新解析后再识别");
        }
        Long agentId = parseLong(configService.getConfigValue("industry.fund.agentId"));
        if (agentId == null) throw new ServiceException("请先配置 industry.fund.agentId");
        AgentVo agent = agentService.queryById(agentId);
        if (agent == null || !"0".equals(agent.getStatus())) throw new ServiceException("产业基金智能体不存在或已停用");

        IndustryFundRecognitionTask task = new IndustryFundRecognitionTask();
        task.setDraftId(draftId);
        task.setAgentId(agentId);
        task.setWorkflowRuntimeId(UUID.randomUUID().toString().replace("-", ""));
        task.setStatus("WAITING");
        task.setProgress(0);
        task.setCurrentStage("WAITING");
        task.setSuccessFileCount(materials.size());
        task.setFailedFileCount(0);
        task.setPromptTokens(0L);
        task.setCompletionTokens(0L);
        task.setRetryCount(0);
        task.setMcpDurationMs(0L);
        task.setMcpCallCount(0);
        task.setMcpFallbackCount(0);
        taskMapper.insert(task);
        log.info("[INDUSTRY_FUND_PIPELINE] stage=TASK_CREATED taskId={} draftId={} agentId={} materialCount={}",
            task.getId(), draftId, agentId, materials.size());
        draftService.updateStatus(draftId, "RECOGNIZING");
        // 使用代理保证异步注解生效
        SpringUtils.getBean(IndustryFundRecognitionService.class).execute(task.getId());
        return task.getId();
    }

    @Async("industryFundRecognitionExecutor")
    public void execute(Long taskId) {
        IndustryFundRecognitionTask task = taskMapper.selectById(taskId);
        if (task == null || !"WAITING".equals(task.getStatus())) return;
        long traceStartedAt = System.currentTimeMillis();
        String currentStage = "START";
        log.info("[INDUSTRY_FUND_PIPELINE] stage=START taskId={} draftId={} agentId={}",
            taskId, task.getDraftId(), task.getAgentId());
        TraceScope traceScope = startTrace(task, traceStartedAt);
        Throwable traceError = null;
        try {
            currentStage = "MATERIAL_PREPARATION";
            updateTask(task, "RUNNING", 15, "MATERIAL_PREPARATION", null);
            IndustryFundDraft draft = draftService.requireDraft(task.getDraftId());
            AgentVo agent = agentService.queryById(task.getAgentId());
            ChatModelVo model = chatModelService.queryById(agent.getModelId());
            if (model == null) throw new ServiceException("智能体未绑定可用的 Chat 模型");
            IndustryFundSkillService.SkillBundle skillBundle = skillService.activeBundle();
            task.setSkillSnapshotJson(JsonUtils.toJsonString(skillBundle.snapshot()));
            taskMapper.updateById(task);

            List<IndustryFundMaterial> factMaterials = materialMapper.selectList(Wrappers.<IndustryFundMaterial>lambdaQuery()
                .eq(IndustryFundMaterial::getDraftId, draft.getId()));
            long retrievalStartedAt = System.currentTimeMillis();
            int factEvidenceLimit = configInt("industry.fund.factEvidenceLimit", 24);
            List<KnowledgeRetrievalVo> evidence = loadDirectMaterialEvidence(taskId, factMaterials, factEvidenceLimit);
            task.setRetrievalDurationMs(System.currentTimeMillis() - retrievalStartedAt);
            task.setEvidenceCount(evidence.size());
            log.info("[INDUSTRY_FUND_PIPELINE] stage=MATERIAL_EVIDENCE_END taskId={} evidenceCount={} durationMs={}",
                taskId, evidence.size(), task.getRetrievalDurationMs());
            if (evidence.isEmpty()) {
                throw new ServiceException("材料解析完成但正文为空，请重新解析材料后再试");
            }
            ensureNotCancelled(taskId);

            currentStage = "AGENT_EXTRACTION";
            updateTask(task, "RUNNING", 45, "AGENT_EXTRACTION", null);
            String prompt = buildPrompt(agent, draft, evidence, skillBundle);
            ChatModel chatModel = extractionModelCache.computeIfAbsent(modelCacheKey(model), ignored ->
                chatServiceFactory.getOriginalService(model.getProviderCode()).buildExtractionChatModel(model,
                    Duration.ofSeconds(configInt("industry.fund.llmTimeoutSeconds", 120)),
                    configInt("industry.fund.maxOutputTokens", 4096)));
            long llmStartedAt = System.currentTimeMillis();
            log.debug("[INDUSTRY_FUND_PIPELINE] stage=LLM_PROMPT taskId={} promptChars={} promptPreview={}",
                taskId, prompt.length(), StringUtils.substring(prompt.replaceAll("[\\r\\n]+", " "), 0, 300));
            log.info("[INDUSTRY_FUND_PIPELINE] stage=LLM_CALL_START taskId={} provider={} model={} endpointHost={} evidenceCount={} promptChars={}",
                taskId, model.getProviderCode(), model.getModelName(), endpointHost(model.getApiHost()),
                evidence.size(), prompt.length());
            String response = TraceNodeTemplate.withNode(traceRecordService, traceProperties,
                "industry-fund-extraction", RagTraceNodeTypes.NODE_LLM_CALL,
                IndustryFundRecognitionService.class.getName(), "execute",
                JsonUtils.toJsonString(Map.of("taskId", taskId, "model", model.getModelName(), "evidenceCount", evidence.size())),
                () -> chatWithNetworkRetry(chatModel, prompt, taskId, model),
                value -> JsonUtils.toJsonString(Map.of("responseLength", value.length())));
            log.info("[INDUSTRY_FUND_PIPELINE] stage=LLM_CALL_END taskId={} provider={} model={} responseChars={} durationMs={}",
                taskId, model.getProviderCode(), model.getModelName(), response.length(), System.currentTimeMillis() - llmStartedAt);
            task.setLlmDurationMs(System.currentTimeMillis() - llmStartedAt);
            ensureNotCancelled(taskId);
            task.setPromptTokens((long) Math.ceil(prompt.length() / 4D));
            task.setCompletionTokens((long) Math.ceil(response.length() / 4D));

            currentStage = "VALIDATING";
            updateTask(task, "RUNNING", 75, "VALIDATING", null);
            long validationStartedAt = System.currentTimeMillis();
            int suggestionCount = persistSuggestions(task, draft, evidence, extractJson(response), skillBundle);
            task.setValidationDurationMs(System.currentTimeMillis() - validationStartedAt);
            log.info("[INDUSTRY_FUND_PIPELINE] stage=VALIDATION_END taskId={} suggestionCount={} durationMs={}",
                taskId, suggestionCount, System.currentTimeMillis() - validationStartedAt);
            ensureSuggestionsFound(suggestionCount);
            ensureNotCancelled(taskId);
            draftService.updateStatus(task.getDraftId(), "REVIEWING");
            task.setFinishedAt(new Date());
            task.setRetryCount(taskRetryCounters.getOrDefault(taskId, new AtomicInteger()).get());
            task.setTotalDurationMs(System.currentTimeMillis() - traceStartedAt);
            updateTask(task, "COMPLETED", 100, "COMPLETED", null);
            log.info("[INDUSTRY_FUND_PIPELINE] stage=COMPLETED taskId={} draftId={} suggestionCount={} durationMs={}",
                taskId, task.getDraftId(), suggestionCount, System.currentTimeMillis() - traceStartedAt);
        } catch (Exception e) {
            IndustryFundRecognitionTask latest = taskMapper.selectById(taskId);
            if (latest != null && "CANCELLED".equals(latest.getStatus())) return;
            traceError = e;
            log.error("[INDUSTRY_FUND_PIPELINE] stage=FAILED taskId={} currentStage={} durationMs={} error={}",
                taskId, currentStage, System.currentTimeMillis() - traceStartedAt, e.getMessage(), e);
            draftService.updateStatus(task.getDraftId(), "DRAFT");
            task.setFinishedAt(new Date());
            task.setRetryCount(taskRetryCounters.getOrDefault(taskId, new AtomicInteger()).get());
            task.setTotalDurationMs(System.currentTimeMillis() - traceStartedAt);
            updateTask(task, "FAILED", 100, "FAILED", providerErrorMessage(e));
        } finally {
            taskRetryCounters.remove(taskId);
            finishTrace(taskId, traceStartedAt, traceError);
            if (traceScope != null) traceScope.close();
        }
    }

    public IndustryFundRecognitionTaskVo getTask(Long taskId) {
        IndustryFundRecognitionTask task = taskMapper.selectById(taskId);
        if (task == null) throw new ServiceException("识别任务不存在");
        return toTaskVo(task);
    }

    public IndustryFundRecognitionTaskVo latestTask(Long draftId) {
        draftService.requireDraft(draftId);
        IndustryFundRecognitionTask task = taskMapper.selectOne(Wrappers.<IndustryFundRecognitionTask>lambdaQuery()
            .eq(IndustryFundRecognitionTask::getDraftId, draftId)
            .orderByDesc(IndustryFundRecognitionTask::getCreateTime)
            .last("limit 1"));
        if (task == null) return null;
        if (isActiveStatus(task.getStatus()) && isStale(task)) failStaleTask(task);
        return toTaskVo(task);
    }

    private IndustryFundRecognitionTask findLatestActiveTask(Long draftId) {
        return taskMapper.selectOne(Wrappers.<IndustryFundRecognitionTask>lambdaQuery()
            .eq(IndustryFundRecognitionTask::getDraftId, draftId)
            .in(IndustryFundRecognitionTask::getStatus, ACTIVE_TASK_STATUSES)
            .orderByDesc(IndustryFundRecognitionTask::getCreateTime)
            .last("limit 1"));
    }

    private boolean isStale(IndustryFundRecognitionTask task) {
        Date heartbeat = task.getUpdateTime() != null ? task.getUpdateTime() : task.getCreateTime();
        return isStaleHeartbeat(heartbeat, System.currentTimeMillis());
    }

    static boolean isActiveStatus(String status) { return ACTIVE_TASK_STATUSES.contains(status); }

    static boolean isStaleHeartbeat(Date heartbeat, long now) {
        return heartbeat != null && now - heartbeat.getTime() > STALE_TASK_MILLIS;
    }

    private void failStaleTask(IndustryFundRecognitionTask task) {
        task.setStatus("FAILED");
        task.setProgress(100);
        task.setCurrentStage("FAILED");
        task.setErrorMessage("识别任务长时间无更新，已自动结束，请重新识别");
        task.setFinishedAt(new Date());
        taskMapper.updateById(task);
        draftService.updateStatus(task.getDraftId(), "DRAFT");
        emitTask(task);
    }

    private IndustryFundRecognitionTaskVo toTaskVo(IndustryFundRecognitionTask task) {
        IndustryFundRecognitionTaskVo vo = new IndustryFundRecognitionTaskVo();
        vo.setId(task.getId()); vo.setDraftId(task.getDraftId()); vo.setAgentId(task.getAgentId());
        vo.setStatus(task.getStatus()); vo.setProgress(task.getProgress()); vo.setCurrentStage(task.getCurrentStage());
        vo.setSuccessFileCount(task.getSuccessFileCount()); vo.setFailedFileCount(task.getFailedFileCount());
        vo.setStartedAt(task.getStartedAt()); vo.setFinishedAt(task.getFinishedAt()); vo.setErrorMessage(task.getErrorMessage());
        vo.setRetrievalDurationMs(task.getRetrievalDurationMs()); vo.setLlmDurationMs(task.getLlmDurationMs());
        vo.setValidationDurationMs(task.getValidationDurationMs()); vo.setTotalDurationMs(task.getTotalDurationMs());
        vo.setEvidenceCount(task.getEvidenceCount()); vo.setPromptTokens(task.getPromptTokens());
        vo.setCompletionTokens(task.getCompletionTokens()); vo.setRetryCount(task.getRetryCount());
        vo.setMcpDurationMs(task.getMcpDurationMs()); vo.setMcpCallCount(task.getMcpCallCount());
        vo.setMcpFallbackCount(task.getMcpFallbackCount());
        vo.setSkillSnapshot(StringUtils.isBlank(task.getSkillSnapshotJson()) ? null
            : JsonUtils.parseObject(task.getSkillSnapshotJson(), Object.class));
        vo.setSuggestionCount(Math.toIntExact(suggestionMapper.selectCount(Wrappers.<IndustryFundFieldSuggestion>lambdaQuery()
            .eq(IndustryFundFieldSuggestion::getTaskId, task.getId()))));
        return vo;
    }

    public SseEmitter subscribe(Long taskId) {
        IndustryFundRecognitionTask task = taskMapper.selectById(taskId);
        if (task == null) throw new ServiceException("识别任务不存在");
        SseEmitter emitter = new SseEmitter(TimeUnit.MINUTES.toMillis(15));
        taskEmitters.computeIfAbsent(taskId, ignored -> new CopyOnWriteArraySet<>()).add(emitter);
        Runnable cleanup = () -> removeEmitter(taskId, emitter);
        emitter.onCompletion(cleanup); emitter.onTimeout(cleanup); emitter.onError(error -> cleanup.run());
        sendTaskEvent(taskId, emitter, toTaskVo(task));
        if (isTerminal(task.getStatus())) emitter.complete();
        return emitter;
    }

    public List<IndustryFundFieldSuggestionVo> suggestions(Long taskId) {
        getTask(taskId);
        return suggestionMapper.selectList(Wrappers.<IndustryFundFieldSuggestion>lambdaQuery()
                .eq(IndustryFundFieldSuggestion::getTaskId, taskId).orderByDesc(IndustryFundFieldSuggestion::getConfidence))
            .stream().map(this::toSuggestionVo).toList();
    }

    public void cancel(Long taskId) {
        IndustryFundRecognitionTask task = taskMapper.selectById(taskId);
        if (task == null) throw new ServiceException("识别任务不存在");
        if (List.of("COMPLETED", "FAILED", "CANCELLED").contains(task.getStatus())) return;
        task.setStatus("CANCELLED"); task.setCurrentStage("CANCELLED"); task.setFinishedAt(new Date());
        taskMapper.updateById(task); draftService.updateStatus(task.getDraftId(), "DRAFT"); emitTask(task);
    }

    public Map<String, Object> configStatus() {
        Map<String, Object> status = new LinkedHashMap<>();
        String vision = configService.getConfigValue("industry.fund.visionModel");
        Long agentId = parseLong(configService.getConfigValue("industry.fund.agentId"));
        AgentVo agent = agentId == null ? null : agentService.queryById(agentId);
        status.put("recognitionMode", "DIRECT_DOCUMENT");
        status.put("knowledgeRequired", false);
        status.put("embeddingModel", null);
        status.put("embeddingReady", false);
        status.put("visionModel", vision);
        status.put("visionReady", StringUtils.isNotBlank(vision) && chatModelService.selectModelByName(vision) != null);
        status.put("rerankModel", null);
        status.put("rerankReady", false);
        status.put("agentId", agentId);
        status.put("agentReady", agent != null && "0".equals(agent.getStatus()) && agent.getModelId() != null);
        status.put("customerKnowledgeIds", List.of());
        status.put("sharedKnowledgeId", null);
        status.put("sharedKnowledgeReady", false);
        status.put("publishedExperienceCount", 0);
        status.put("vectorStore", null);
        status.put("ready", Boolean.TRUE.equals(status.get("agentReady")));
        return status;
    }

    @Transactional(rollbackFor = Exception.class)
    public void apply(Long taskId, Collection<Long> ids) {
        IndustryFundRecognitionTask task = taskMapper.selectById(taskId);
        if (task == null || !"COMPLETED".equals(task.getStatus())) throw new ServiceException("识别任务尚未完成");
        List<IndustryFundFieldSuggestion> selected = suggestionMapper.selectList(Wrappers.<IndustryFundFieldSuggestion>lambdaQuery()
            .eq(IndustryFundFieldSuggestion::getTaskId, taskId).in(IndustryFundFieldSuggestion::getId, ids));
        Map<String, Object> values = new LinkedHashMap<>();
        for (IndustryFundFieldSuggestion item : selected) {
            values.put(item.getFieldCode(), JsonUtils.parseObject(item.getSuggestedValueJson(), Object.class));
        }
        Set<String> appliedFields = draftService.mergeRecognizedValues(task.getDraftId(), values);
        for (IndustryFundFieldSuggestion item : selected) {
            if (!appliedFields.contains(item.getFieldCode())) continue;
            item.setStatus("ACCEPTED");
            suggestionMapper.updateById(item);
        }
    }

    /** 直接把材料表中的解析正文切成证据，不访问知识库、嵌入模型、向量库或重排模型。 */
    private List<KnowledgeRetrievalVo> loadDirectMaterialEvidence(Long taskId,
                                                                   List<IndustryFundMaterial> materials,
                                                                   int limit) {
        int chunkSize = configInt("industry.fund.evidenceMaxChars", 1800);
        int overlap = Math.min(100, Math.max(0, chunkSize / 10));
        List<KnowledgeRetrievalVo> candidates = new ArrayList<>();
        for (IndustryFundMaterial material : materials) {
            String content = StringUtils.defaultString(material.getParsedContent()).strip();
            if (content.isEmpty()) continue;
            int step = Math.max(1, chunkSize - overlap);
            int chunkIndex = 0;
            for (int start = 0; start < content.length(); start += step) {
                int end = Math.min(content.length(), start + chunkSize);
                candidates.add(KnowledgeRetrievalVo.builder()
                    .id(material.getId() + ":" + chunkIndex)
                    .docId(StringUtils.defaultIfBlank(material.getDocId(), "material-" + material.getId()))
                    .idx(chunkIndex)
                    .content(content.substring(start, end))
                    .score(1D)
                    .sourceName(StringUtils.defaultIfBlank(material.getFileName(), "项目材料"))
                    .build());
                chunkIndex++;
                if (end >= content.length()) break;
            }
        }
        List<KnowledgeRetrievalVo> selected = selectPersistedEvidence(candidates, limit);
        log.info("[INDUSTRY_FUND_PIPELINE] stage=DIRECT_DOCUMENT_EVIDENCE taskId={} materialCount={} chunkCount={} selectedCount={}",
            taskId, materials.size(), candidates.size(), selected.size());
        return selected;
    }

    /** 按文档轮询选取原始分片，避免多个材料时前一个文档占满证据上限。 */
    static List<KnowledgeRetrievalVo> selectPersistedEvidence(Collection<KnowledgeRetrievalVo> candidates, int limit) {
        Map<String, List<KnowledgeRetrievalVo>> byDocument = candidates.stream()
            .collect(Collectors.groupingBy(hit -> Objects.toString(hit.getDocId(), "unknown"),
                LinkedHashMap::new, Collectors.toList()));
        List<KnowledgeRetrievalVo> selected = new ArrayList<>();
        for (int fragmentIndex = 0; selected.size() < Math.max(1, limit); fragmentIndex++) {
            boolean added = false;
            for (List<KnowledgeRetrievalVo> documentFragments : byDocument.values()) {
                if (fragmentIndex >= documentFragments.size()) continue;
                selected.add(documentFragments.get(fragmentIndex));
                added = true;
                if (selected.size() >= Math.max(1, limit)) break;
            }
            if (!added) break;
        }
        return selected;
    }

    private String buildPrompt(AgentVo agent, IndustryFundDraft draft, List<KnowledgeRetrievalVo> evidence,
                               IndustryFundSkillService.SkillBundle skillBundle) {
        StringBuilder context = new StringBuilder();
        for (int i = 0; i < evidence.size(); i++) {
            KnowledgeRetrievalVo item = evidence.get(i);
            context.append("[E").append(i + 1).append("] 来源=").append(item.getSourceName())
                .append("; docId=").append(item.getDocId()).append("\n")
                .append(trimEvidence(item.getContent())).append("\n\n");
        }
        IndustryFundPromptService.RenderedPrompt rendered = promptService.renderActive(Map.of(
            "agentSystemPrompt", StringUtils.defaultString(agent.getSystemPrompt()),
            "skillPrompt", StringUtils.defaultString(skillBundle.prompt()),
            "fieldDefinitions", skillBundle.fieldDefinitionsJson(),
            "currentDraft", StringUtils.defaultIfBlank(draft.getFormDataJson(), "{}"),
            "formatGuidance", "",
            "documentEvidence", context.toString()));
        log.info("[INDUSTRY_FUND_PIPELINE] stage=PROMPT_RENDERED promptKey={} version={} checksum={} chars={}",
            rendered.promptKey(), rendered.version(), rendered.checksum(), rendered.content().length());
        return rendered.content();
    }

    private int persistSuggestions(IndustryFundRecognitionTask task, IndustryFundDraft draft,
                                    List<KnowledgeRetrievalVo> evidence, String json,
                                    IndustryFundSkillService.SkillBundle skillBundle) throws Exception {
        JsonNode root;
        try {
            root = JsonUtils.getObjectMapper().readTree(json);
        } catch (JsonEOFException truncated) {
            String recovered = recoverCompleteJsonArray(json);
            root = JsonUtils.getObjectMapper().readTree(recovered);
            log.warn("[INDUSTRY_FUND_PIPELINE] stage=JSON_TRUNCATION_RECOVERED taskId={} originalChars={} recoveredChars={} recoveredItems={}",
                task.getId(), json.length(), recovered.length(), root.size());
        }
        if (!root.isArray()) throw new ServiceException("模型未返回字段数组");
        Map<String, List<String>> optionCandidates = new LinkedHashMap<>();
        for (JsonNode node : root) {
            String code = node.path("fieldCode").asText();
            String type = fieldType(code, skillBundle);
            if (("select".equals(type) || "multi-select".equals(type)) && skillBundle.allowedFields().contains(code)
                && node.get("value") != null && !node.get("value").isNull()) {
                Object value = JsonUtils.getObjectMapper().treeToValue(node.get("value"), Object.class);
                optionCandidates.computeIfAbsent(code, ignored -> new ArrayList<>())
                    .addAll(optionCandidateValues(value, node.path("displayValue").asText(), type));
            }
        }
        Map<String, IndustryFundOptionService.MatchResult> matchedOptions = new HashMap<>();
        Set<String> staleMcpFields = Set.of();
        if (!optionCandidates.isEmpty()) {
            optionCandidates.replaceAll((code, values) -> values.stream().filter(StringUtils::isNotBlank).distinct().toList());
            long mcpStartedAt = System.currentTimeMillis();
            IndustryFundSkillToolExecutor.MatchExecution batch = skillToolExecutor.matchOptions(skillBundle, optionCandidates);
            task.setMcpDurationMs((task.getMcpDurationMs() == null ? 0 : task.getMcpDurationMs())
                + System.currentTimeMillis() - mcpStartedAt);
            task.setMcpCallCount((task.getMcpCallCount() == null ? 0 : task.getMcpCallCount()) + batch.callCount());
            task.setMcpFallbackCount((task.getMcpFallbackCount() == null ? 0 : task.getMcpFallbackCount())
                + batch.fallbackCount());
            staleMcpFields = batch.staleFields();
            for (Map<String, Object> match : batch.matches()) {
                if (!Boolean.TRUE.equals(match.get("matched"))) continue;
                Object score = match.get("score");
                matchedOptions.put(IndustryFundFieldValidator.matchKey(Objects.toString(match.get("fieldCode"), ""),
                    Objects.toString(match.get("input"), "")), new IndustryFundOptionService.MatchResult(
                    Objects.toString(match.get("value"), ""), Objects.toString(match.get("label"), ""),
                    score instanceof Number number ? number.doubleValue() : .5D));
            }
            taskMapper.updateById(task);
        }
        JsonNode current = JsonUtils.getObjectMapper().readTree(StringUtils.defaultIfBlank(draft.getFormDataJson(), "{}"));
        suggestionMapper.delete(Wrappers.<IndustryFundFieldSuggestion>lambdaQuery().eq(IndustryFundFieldSuggestion::getTaskId, task.getId()));
        int inserted = 0;
        for (JsonNode node : root) {
            String code = node.path("fieldCode").asText();
            if (StringUtils.isBlank(code) || !skillBundle.allowedFields().contains(code)
                || node.get("value") == null || node.get("value").isNull()) continue;
            String generationType = node.path("generationType").asText("EXTRACTED").toUpperCase(Locale.ROOT);
            if (!"EXTRACTED".equals(generationType) && !"POLISHED".equals(generationType)) continue;
            boolean polishedValue = "POLISHED".equals(generationType);
            if (polishedValue && !allowsPolish(code, skillBundle)) {
                log.warn("[INDUSTRY_FUND_PIPELINE] stage=FIELD_REJECTED reason=POLISH_NOT_ALLOWED taskId={} field={}",
                    task.getId(), code);
                continue;
            }
            double confidence = Math.max(0, Math.min(1, node.path("confidence").asDouble(0.5)));
            if (polishedValue) confidence = Math.min(confidence, 0.85D);
            Object rawValue = JsonUtils.getObjectMapper().treeToValue(node.get("value"), Object.class);
            IndustryFundFieldValidator.ValidationResult checked = fieldValidator.validateWithMatches(
                code, fieldType(code, skillBundle), rawValue, node.path("displayValue").asText(), matchedOptions);
            confidence = Math.min(confidence, checked.score());
            if (staleMcpFields.contains(code)) {
                confidence = Math.min(confidence, .85D);
            }
            IndustryFundFieldSuggestion item = new IndustryFundFieldSuggestion();
            item.setTaskId(task.getId()); item.setDraftId(task.getDraftId()); item.setFieldCode(code);
            item.setSourceExpression(StringUtils.substring(
                node.path("sourceExpression").asText().replaceAll("[\\r\\n]+", " ").trim(), 0, 255));
            item.setCurrentValueJson(current.has(code) ? current.get(code).toString() : null);
            item.setSuggestedValueJson(JsonUtils.toJsonString(checked.value())); item.setDisplayValue(checked.displayValue());
            item.setConfidence(confidence); item.setConfidenceLevel(confidence >= .85 ? "HIGH" : confidence >= .6 ? "MEDIUM" : "LOW");
            item.setStatus("SUGGESTED"); item.setReasoningSummary(node.path("reasoning").asText());
            List<Map<String, Object>> refs = new ArrayList<>();
            for (JsonNode idx : node.path("evidenceIndexes")) {
                int position = idx.asInt() - 1;
                if (position >= 0 && position < evidence.size()) {
                    KnowledgeRetrievalVo hit = evidence.get(position);
                    refs.add(Map.of("sourceName", Objects.toString(hit.getSourceName(), ""), "docId", Objects.toString(hit.getDocId(), ""),
                        "quote", StringUtils.substring(hit.getContent(), 0, 500), "score", hit.getScore() == null ? 0D : hit.getScore()));
                }
            }
            item.setEvidenceJson(JsonUtils.toJsonString(refs));
            if (refs.isEmpty()) { item.setConfidenceLevel("LOW"); item.setValidationMessage("未返回有效证据引用"); }
            if (polishedValue && !refs.isEmpty()) {
                item.setValidationMessage("AI基于材料证据归纳润色，请人工确认后回填");
            }
            if (!checked.valid()) { item.setConfidenceLevel("LOW"); item.setValidationMessage(checked.message()); }
            else if (staleMcpFields.contains(code)) {
                item.setValidationMessage("码值MCP暂不可用，本次使用最近成功缓存，请人工确认");
            }
            suggestionMapper.insert(item);
            inserted++;
        }
        return inserted;
    }

    private List<String> optionCandidateValues(Object value, String displayValue, String type) {
        if ("multi-select".equals(type)) {
            if (value instanceof Collection<?> values) return values.stream().filter(Objects::nonNull)
                .map(Object::toString).filter(StringUtils::isNotBlank).toList();
            return Arrays.stream(StringUtils.defaultIfBlank(displayValue, Objects.toString(value, ""))
                    .split("[、,，;；/\\n]+"))
                .map(String::trim).filter(StringUtils::isNotBlank).toList();
        }
        return List.of(StringUtils.defaultIfBlank(displayValue, Objects.toString(value, "")));
    }


    /**
     * 仅恢复顶层数组中已经完整结束的对象，丢弃被 token 上限截断的最后一个对象。
     * 字符串中的括号和转义字符不会参与层级计算。
     */
    static String recoverCompleteJsonArray(String json) {
        if (StringUtils.isBlank(json)) throw new ServiceException("模型返回为空，无法恢复");
        int arrayStart = json.indexOf('[');
        if (arrayStart < 0) throw new ServiceException("模型返回不是JSON数组，无法恢复");
        List<String> completeObjects = new ArrayList<>();
        boolean inString = false;
        boolean escaped = false;
        int arrayDepth = 0;
        int objectDepth = 0;
        int objectStart = -1;
        for (int index = arrayStart; index < json.length(); index++) {
            char current = json.charAt(index);
            if (inString) {
                if (escaped) escaped = false;
                else if (current == '\\') escaped = true;
                else if (current == '"') inString = false;
                continue;
            }
            if (current == '"') {
                inString = true;
            } else if (current == '[') {
                arrayDepth++;
            } else if (current == ']') {
                arrayDepth--;
            } else if (current == '{') {
                if (arrayDepth == 1 && objectDepth == 0) objectStart = index;
                objectDepth++;
            } else if (current == '}' && objectDepth > 0) {
                objectDepth--;
                if (arrayDepth == 1 && objectDepth == 0 && objectStart >= 0) {
                    completeObjects.add(json.substring(objectStart, index + 1));
                    objectStart = -1;
                }
            }
        }
        if (completeObjects.isEmpty()) throw new ServiceException("模型JSON在首个字段完成前已截断");
        return "[" + String.join(",", completeObjects) + "]";
    }

    private IndustryFundFieldSuggestionVo toSuggestionVo(IndustryFundFieldSuggestion item) {
        IndustryFundFieldSuggestionVo vo = new IndustryFundFieldSuggestionVo();
        vo.setId(item.getId()); vo.setTaskId(item.getTaskId()); vo.setDraftId(item.getDraftId()); vo.setFieldCode(item.getFieldCode());
        vo.setSourceExpression(item.getSourceExpression());
        vo.setCurrentValue(parseValue(item.getCurrentValueJson())); vo.setSuggestedValue(parseValue(item.getSuggestedValueJson()));
        vo.setDisplayValue(item.getDisplayValue()); vo.setConfidence(item.getConfidence()); vo.setConfidenceLevel(item.getConfidenceLevel());
        vo.setStatus(item.getStatus()); vo.setReasoningSummary(item.getReasoningSummary()); vo.setEvidence(parseValue(item.getEvidenceJson()));
        vo.setValidationMessage(item.getValidationMessage()); return vo;
    }

    private Object parseValue(String json) { return StringUtils.isBlank(json) ? null : JsonUtils.parseObject(json, Object.class); }
    private String fieldType(String code, IndustryFundSkillService.SkillBundle skillBundle) {
        var contract = skillBundle.fieldContracts().get(code);
        return contract == null ? "text" : contract.getType();
    }
    private boolean allowsPolish(String code, IndustryFundSkillService.SkillBundle skillBundle) {
        var contract = skillBundle.fieldContracts().get(code);
        return contract != null && "EXTRACT_OR_POLISH".equals(contract.getGenerationMode());
    }
    private void updateTask(IndustryFundRecognitionTask task, String status, int progress, String stage, String error) {
        task.setStatus(status); task.setProgress(progress); task.setCurrentStage(stage); task.setErrorMessage(error);
        if (task.getStartedAt() == null) task.setStartedAt(new Date());
        taskMapper.updateById(task);
        // MyBatis-Plus 默认忽略 null 更新；成功重试时需要显式清除之前留下的失败原因。
        if (error == null) {
            taskMapper.update(null, Wrappers.<IndustryFundRecognitionTask>lambdaUpdate()
                .eq(IndustryFundRecognitionTask::getId, task.getId())
                .set(IndustryFundRecognitionTask::getErrorMessage, null));
        }
        emitTask(task);
    }
    static void ensureSuggestionsFound(int suggestionCount) {
        if (suggestionCount == 0) {
            throw new ServiceException("未识别到可回填字段，请确认材料包含表单字段信息，并检查智能填单 Prompt 是否保留材料、字段契约和 Skill 上下文");
        }
    }
    private String trimEvidence(String content) {
        return StringUtils.substring(StringUtils.defaultString(content), 0,
            configInt("industry.fund.evidenceMaxChars", 1800));
    }
    private int configInt(String key, int defaultValue) {
        try {
            String value = configService.getConfigValue(key);
            return StringUtils.isBlank(value) ? defaultValue : Math.max(1, Integer.parseInt(value));
        } catch (RuntimeException error) {
            log.warn("产业基金性能参数无效，使用默认值: key={}, default={}", key, defaultValue);
            return defaultValue;
        }
    }
    private String modelCacheKey(ChatModelVo model) {
        return String.join("|", Objects.toString(model.getProviderCode(), ""), Objects.toString(model.getApiHost(), ""),
            Objects.toString(model.getModelName(), ""), Integer.toHexString(Objects.toString(model.getApiKey(), "").hashCode()),
            Integer.toString(configInt("industry.fund.llmTimeoutSeconds", 120)),
            Integer.toString(configInt("industry.fund.maxOutputTokens", 4096)));
    }
    private boolean isTerminal(String status) { return List.of("COMPLETED", "FAILED", "CANCELLED").contains(status); }
    private void emitTask(IndustryFundRecognitionTask task) {
        Set<SseEmitter> emitters = taskEmitters.get(task.getId());
        if (emitters == null || emitters.isEmpty()) return;
        IndustryFundRecognitionTaskVo payload = toTaskVo(task);
        emitters.forEach(emitter -> sendTaskEvent(task.getId(), emitter, payload));
        if (isTerminal(task.getStatus())) {
            emitters.forEach(SseEmitter::complete);
            taskEmitters.remove(task.getId());
        }
    }
    private void sendTaskEvent(Long taskId, SseEmitter emitter, IndustryFundRecognitionTaskVo payload) {
        try { emitter.send(SseEmitter.event().name("task").data(payload)); }
        catch (Exception error) { removeEmitter(taskId, emitter); }
    }
    private void removeEmitter(Long taskId, SseEmitter emitter) {
        Set<SseEmitter> emitters = taskEmitters.get(taskId);
        if (emitters == null) return;
        emitters.remove(emitter);
        if (emitters.isEmpty()) taskEmitters.remove(taskId, emitters);
    }
    private Long parseLong(String value) { try { return StringUtils.isBlank(value) ? null : Long.valueOf(value); } catch (Exception e) { return null; } }
    private void ensureNotCancelled(Long taskId) {
        IndustryFundRecognitionTask task = taskMapper.selectById(taskId);
        if (task != null && "CANCELLED".equals(task.getStatus())) throw new ServiceException("识别任务已取消");
    }
    private TraceScope startTrace(IndustryFundRecognitionTask task, long startedAt) {
        if (!traceProperties.isEnabled()) return null;
        TraceRun run = new TraceRun(); run.setTraceId(task.getWorkflowRuntimeId());
        run.setTraceName("industry-fund-recognition"); run.setBusinessType("INDUSTRY_FUND_RECOGNITION");
        run.setBusinessId(String.valueOf(task.getId())); run.setUserId(task.getCreateBy());
        try { run.setTenantId(LoginHelper.getTenantId()); } catch (Exception ignored) { }
        run.setStatus(TraceConstants.STATUS_RUNNING); run.setStartTime(new Date(startedAt));
        run.setMetadata(JsonUtils.toJsonString(Map.of("taskId", task.getId(), "draftId", task.getDraftId(), "agentId", task.getAgentId())));
        try {
            traceRecordService.startRun(run);
            return TraceContext.begin(run.getTraceId(), run.getBusinessType(), run.getBusinessId(), run.getUserId(), run.getTenantId());
        } catch (Exception e) { log.warn("创建产业基金 Trace 失败: {}", e.getMessage()); return null; }
    }
    private void finishTrace(Long taskId, long startedAt, Throwable error) {
        if (!traceProperties.isEnabled()) return;
        IndustryFundRecognitionTask latest = taskMapper.selectById(taskId);
        if (latest == null || StringUtils.isBlank(latest.getWorkflowRuntimeId())) return;
        String status = "COMPLETED".equals(latest.getStatus()) ? TraceConstants.STATUS_SUCCESS : TraceConstants.STATUS_ERROR;
        try { traceRecordService.finishRun(latest.getWorkflowRuntimeId(), status,
            TracePayloadUtils.error(error, traceProperties), new Date(), System.currentTimeMillis() - startedAt); }
        catch (Exception e) { log.warn("结束产业基金 Trace 失败: {}", e.getMessage()); }
    }
    private String extractJson(String response) {
        if (StringUtils.isBlank(response)) throw new ServiceException("模型返回为空");
        int start = response.indexOf('['), end = response.lastIndexOf(']');
        if (start < 0 || end <= start) throw new ServiceException("模型返回不是JSON数组");
        return response.substring(start, end + 1);
    }

    private String chatWithNetworkRetry(ChatModel chatModel, String prompt, Long taskId, ChatModelVo model) {
        RuntimeException lastError = null;
        for (int attempt = 1; attempt <= LLM_NETWORK_MAX_ATTEMPTS; attempt++) {
            try {
                return chatModel.chat(prompt);
            } catch (RuntimeException error) {
                lastError = error;
                if (!isTransientNetworkError(error) || attempt == LLM_NETWORK_MAX_ATTEMPTS) {
                    throw error;
                }
                long delayMs = 1000L * attempt;
                taskRetryCounters.computeIfAbsent(taskId, ignored -> new AtomicInteger()).incrementAndGet();
                log.warn("[INDUSTRY_FUND_PIPELINE] stage=LLM_CALL_RETRY taskId={} provider={} model={} endpointHost={} attempt={} maxAttempts={} delayMs={} error={}",
                    taskId, model.getProviderCode(), model.getModelName(), endpointHost(model.getApiHost()),
                    attempt, LLM_NETWORK_MAX_ATTEMPTS, delayMs, rootMessage(error));
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw error;
                }
            }
        }
        throw lastError;
    }

    static boolean isTransientNetworkError(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof SSLException || current instanceof EOFException
                || current instanceof SocketTimeoutException || current instanceof SocketException) {
                return true;
            }
            String message = current.getMessage();
            if (message != null && (message.contains("Remote host terminated the handshake")
                || message.contains("SSL peer shut down incorrectly") || message.contains("request timed out")
                || message.contains("EOF reached while reading"))) {
                return true;
            }
        }
        return false;
    }

    private String endpointHost(String apiHost) {
        try {
            URI uri = URI.create(StringUtils.defaultString(apiHost));
            return StringUtils.defaultIfBlank(uri.getHost(), "unknown");
        } catch (Exception ignored) {
            return "invalid";
        }
    }

    private String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null) current = current.getCause();
        return StringUtils.substring(Objects.toString(current.getMessage(), current.getClass().getSimpleName()), 0, 300);
    }

    private String providerErrorMessage(Throwable error) {
        String message = Objects.toString(error.getMessage(), "");
        if (message.contains("Workspace.AccessDenied") || message.contains("Workspace access denied")) {
            return "大模型调用失败：当前 API Key 无权访问模型所在的百炼业务空间。"
                + "请在【模型管理】中为该模型更换同一地域、同一业务空间的 API Key，"
                + "或在百炼控制台为子业务空间授权该模型。";
        }
        if (message.contains("Model.AccessDenied") || message.contains("Model access denied")) {
            return "大模型调用失败：当前 API Key 没有该模型的调用权限，请在百炼业务空间中授权后重试。";
        }
        return StringUtils.substring(message, 0, 1000);
    }
}
