package org.ruoyi.service.prospectus;

import com.fasterxml.jackson.core.type.TypeReference;
import org.apache.commons.codec.digest.DigestUtils;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.ruoyi.common.chat.domain.bo.chat.ChatModelBo;
import org.ruoyi.common.chat.domain.vo.chat.ChatModelVo;
import org.ruoyi.common.chat.service.chat.IChatModelService;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.common.core.service.OssService;
import org.ruoyi.common.json.utils.JsonUtils;
import org.ruoyi.common.satoken.utils.LoginHelper;
import org.ruoyi.common.tenant.helper.TenantHelper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Supplier;

import static org.ruoyi.service.prospectus.ProspectusContent.*;

@Slf4j
@Service
public class ProspectusService {
    private static final String PROJECT = "biz_prospectus_project";
    private static final String DEEPSEEK_FLASH = "deepseek-flash";
    private static final String MATERIALS_ONLY_SKILL = "materials";
    private static final String MATERIAL = "biz_prospectus_material";
    private static final Set<String> TYPES = Set.of(".pdf", ".doc", ".docx", ".xls", ".xlsx", ".txt", ".csv");
    private static final TypeReference<List<Chapter>> CHAPTERS = new TypeReference<>() { };
    private static final TypeReference<List<Passage>> PASSAGES = new TypeReference<>() { };
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final OssService oss;
    private final IChatModelService models;
    private final ProspectusDocuments documents;
    private final ProspectusWriter writer;
    private final ProspectusSkill skill;
    private final ProspectusClientDraft clientDraft;
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(32), task -> {
            Thread thread = new Thread(task, "prospectus-worker");
            thread.setDaemon(true);
            return thread;
        });

    private final ThreadPoolExecutor materialWorkers;
    private final ThreadPoolExecutor chapterWorkers;

    private final ScheduledExecutorService heartbeats = Executors.newScheduledThreadPool(2);
    private record GenerationBudget(long modelSeconds, long publishSeconds, long stopSeconds) {
        static GenerationBudget forSkill(String id, int chapterConcurrency, int remainingChapters) {
            boolean extended = "backfill".equals(id) || "renewal".equals(id) || ProspectusImportedSkills.LATEST.equals(id);
            // Allow the same number of active chapters per window when local parallelism is reduced.
            int window = Math.max(1, (Math.min(4, remainingChapters) + chapterConcurrency - 1) / chapterConcurrency);
            return extended ? new GenerationBudget(835L * window, 875L * window, 890L * window)
                : new GenerationBudget(235L * window, 275L * window, 290L * window);
        }
    }

    public ProspectusService(JdbcTemplate jdbc, TransactionTemplate transaction, OssService oss,
                             IChatModelService models, ProspectusDocuments documents, ProspectusWriter writer,
                             ProspectusSkill skill, ProspectusClientDraft clientDraft,
                             @Value("${prospectus.material-workers:3}") int materialConcurrency,
                             @Value("${prospectus.chapter-workers:4}") int chapterConcurrency) {
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.oss = oss;
        this.models = models;
        this.documents = documents;
        this.writer = writer;
        this.skill = skill;
        this.clientDraft = clientDraft;
        this.materialWorkers = taskPool(materialConcurrency, 3, "prospectus-material");
        this.chapterWorkers = taskPool(chapterConcurrency, 4, "prospectus-chapter");
    }

    private static ThreadPoolExecutor taskPool(int concurrency, int maximum, String name) {
        int threads = Math.max(1, Math.min(concurrency, maximum));
        return new ThreadPoolExecutor(threads, threads, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(32), task -> {
                Thread thread = new Thread(task, name);
                thread.setDaemon(true);
                return thread;
            });
    }

    @PreDestroy
    void stop() {
        workers.shutdownNow();
        materialWorkers.shutdownNow();
        chapterWorkers.shutdownNow();
        heartbeats.shutdownNow();
    }

    public record NewProject(String name, String period, Long modelId) { }
    public record ChangeModel(Long modelId) { }
    public record Rewrite(List<String> chapters, boolean resume, String skillId) { }
    public record EditedBlock(String id, String text, List<List<String>> rows) { }
    public record Edit(int revision, List<EditedBlock> blocks) { }
    public record Review(int revision, boolean reviewed) { }
    public record ModelOption(Long id, String name, String provider, boolean configured) { }
    public record Summary(long id, String name, String period, Long modelId, String jobState, boolean hasDraft,
                          String updatedAt) { }
    public record Asset(long id, String name, String kind, String state, String message) { }
    public record Job(String state, int progress, int total, String message, long tokens, long elapsedMs, boolean canResume) { }
    public record Detail(Summary project, int revision, int materialRevision, List<Asset> materials,
                         List<Chapter> chapters, Job job) { }
    public record ClientDetail(Summary project, int revision, List<Asset> materials, Job job) { }
    private record Scope(String tenant, long owner) { }
    private record ProjectRow(Summary summary, int revision, int materialRevision, String outline, String draft,
                              Job job, String token, Checkpoint checkpoint) { }
    private record Checkpoint(int revision, int sourceRevision, List<String> target, List<Chapter> completed,
                              String skillId, Integer skillVersion, Map<String, String> chapterRules) { }
    private record MaterialRow(Asset asset, long ossId, String passages) { }

    public List<ModelOption> modelOptions() {
        ChatModelBo query = new ChatModelBo();
        query.setCategory("chat");
        query.setModelShow("Y");
        var options = models.queryList(query);
        var available = options.stream().anyMatch(model -> isGateway(model)) ? documents.gatewayModels() : List.<String>of();
        return options.stream().map(model -> new ModelOption(model.getId(), model.getModelName(),
            model.getProviderCode(), configured(model, available))).toList();
    }

    public List<Summary> list() {
        return list(false);
    }

    public List<Summary> clientProjects() {
        return list(true);
    }

    private List<Summary> list(boolean client) {
        Scope scope = scope();
        return jdbc.query("""
            SELECT id,name,period,model_id,job_state,draft IS NOT NULL AS has_draft,updated_at
            FROM biz_prospectus_project WHERE tenant_id=? AND owner_id=? AND (client_request IS NOT NULL)=?
            ORDER BY updated_at DESC,id DESC
            """, (rs, index) -> summary(rs), scope.tenant(), scope.owner(), client);
    }

    public long createClient(String instruction) {
        Scope scope = scope();
        String request = instruction == null || instruction.isBlank() ? "根据本期底稿生成所选募集说明书章节"
            : required(instruction, 2000, "撰写要求最多 2000 字");
        var available = modelOptions().stream().filter(ModelOption::configured).toList();
        ModelOption model = available.stream()
            .filter(item -> "deepseek".equals(item.provider()) && DEEPSEEK_FLASH.equals(item.name()))
            .max(java.util.Comparator.comparing(ModelOption::id))
            .or(() -> available.stream().filter(item -> "deepseek".equals(item.provider())
                && "deepseek-v4-flash".equals(item.name())).findFirst())
            .orElseGet(() -> available.stream().findFirst()
                .orElseThrow(() -> new ServiceException("暂无可用撰写模型")));
        return insert("""
            INSERT INTO biz_prospectus_project (tenant_id,owner_id,name,period,model_id,client_request)
            VALUES (?,?,?,?,?,?)
            """, scope.tenant(), scope.owner(), "定向募集说明书", "报告期以材料为准", model.id(), request);
    }

    public void assertClientProject(long id) {
        clientRequest(id, scope());
    }

    private String clientRequest(long id, Scope scope) {
        return jdbc.query("""
            SELECT client_request FROM biz_prospectus_project
            WHERE id=? AND tenant_id=? AND owner_id=? AND client_request IS NOT NULL
            """, (rs, i) -> rs.getString(1), id, scope.tenant(), scope.owner()).stream().findFirst()
            .orElseThrow(() -> new ServiceException("撰写任务不存在或无权访问"));
    }

    public void generateClient(long id, List<String> selected) {
        Scope scope = scope();
        startMaterialDraft(id, scope, clientRequest(id, scope), false, selected);
    }

    private void startMaterialDraft(long id, Scope scope, String request, boolean retry, List<String> selected) {
        expire(id, scope);
        Map<String, String> rules = clientDraft.rules();
        String token = UUID.randomUUID().toString();
        Checkpoint checkpoint = transaction.execute(status -> {
            ProjectRow row = project(id, scope, true);
            requireIdle(row);
            if (request == null) {
                if (count(id, "kind='TEMPLATE'") != 0) {
                    throw new ServiceException("此项目已上传上期说明书，请在项目中选择按模板撰写的 Skill");
                }
                if (retry && (!row.job().canResume() || row.checkpoint() == null
                    || !ProspectusClientDraft.MODE.equals(row.checkpoint().skillId()))) {
                    throw new ServiceException("没有可继续的本期材料撰写任务");
                }
                ChatModelVo model = availableModel(row.summary().modelId());
                if (!configured(model, isGateway(model) ? documents.gatewayModels() : List.of())) {
                    throw new ServiceException("所选模型未配置调用信息，请到模型管理完成配置");
                }
            }
            if (count(id, "kind='SOURCE' AND state='READY'") == 0) {
                throw new ServiceException("请至少上传一份可用底稿");
            }
            if (count(id, "kind='SOURCE' AND state<>'READY'") != 0) {
                throw new ServiceException("请等待材料解析完成，或重试、移除解析失败的材料");
            }
            List<String> target = retry ? row.checkpoint().target() : materialTargets(selected);
            if (!rules.keySet().containsAll(target)) throw new ServiceException("所选章节的 Skill 未部署");
            Checkpoint fresh = retry ? row.checkpoint() : new Checkpoint(row.revision(), row.materialRevision(), target,
                List.of(), ProspectusClientDraft.MODE, null, rules);
            beginJob(id, token, fresh, 0, 0);
            return fresh;
        });
        try {
            workers.execute(() -> TenantHelper.dynamic(scope.tenant(), () ->
                dispatchClient(id, scope, token, checkpoint, request)));
        } catch (RejectedExecutionException error) {
            failJob(id, token, "当前任务较多，请稍后重试", 0);
        }
    }

    private void dispatchClient(long id, Scope scope, String token, Checkpoint checkpoint, String request) {
        long start = System.nanoTime();
        var heartbeat = heartbeats.scheduleWithFixedDelay(() -> {
            try {
                progress(id, token, 0);
            } catch (RuntimeException error) {
                log.debug("Prospectus client heartbeat stopped for {}", id);
            }
        }, 10, 10, TimeUnit.SECONDS);
        try {
            ProjectRow row = project(id, scope, false);
            if (!token.equals(row.token())) return;
            ChatModelVo model = availableModel(row.summary().modelId());
            var targets = checkpoint.target();
            var finalized = new HashMap<String, Chapter>();
            checkpoint.completed().forEach(chapter -> finalized.put(chapter.id(), chapter));
            List<ProspectusClientData.Material> materials = targets.stream()
                .anyMatch(target -> target.equals(ProspectusClientDraft.RISK) || target.equals(ProspectusClientDraft.ISSUER))
                ? clientMaterials(id) : List.of();
            String instruction = request == null ? "项目名称 " + row.summary().name() + "。项目报告期或发行期 "
                + row.summary().period() + "。发行主体和实际披露日期以底稿为准。" : request;
            var order = List.of(ProspectusClientDraft.ISSUER, ProspectusClientDraft.RISK,
                ProspectusClientDraft.FINANCE, ProspectusClientDraft.DEBT);
            var financialData = targets.stream().anyMatch(target -> target.equals(ProspectusClientDraft.FINANCE)
                || target.equals(ProspectusClientDraft.DEBT)) ? financialData(id, scope) : null;
            String issuerName = "";
            String issuerPeriod = "";
            for (String target : order) {
                if (!targets.contains(target) || finalized.containsKey(target)) continue;
                progress(id, token, 0);
                jdbc.update("UPDATE " + PROJECT + " SET job_message=? WHERE id=? AND job_token=? AND job_state='RUNNING'",
                    "正在撰写第" + ProspectusClientDraft.TARGETS.entrySet().stream()
                        .filter(pair -> pair.getValue().equals(target)).findFirst().orElseThrow().getKey() + "章", id, token);
                Chapter chapter;
                if (target.equals(ProspectusClientDraft.RISK) || target.equals(ProspectusClientDraft.ISSUER)) {
                    var result = clientDraft.write(target, instruction, materials, checkpoint.chapterRules().get(target),
                        model, row.materialRevision(), usage -> progress(id, token, usage));
                    chapter = result.chapter();
                    if (target.equals(ProspectusClientDraft.ISSUER)) {
                        issuerName = result.issuer();
                        issuerPeriod = result.period();
                        if (!issuerName.isBlank()) instruction += "\n已从材料识别的发行人 " + issuerName;
                    }
                } else {
                    boolean finance = target.equals(ProspectusClientDraft.FINANCE);
                    var blocks = new ArrayList<Block>(finance ? financialData.mainStatements() : List.of());
                    if (finance && !financialData.financialDetails().isEmpty()) {
                        blocks.add(new Block(target + "-details", "heading", "三、财务附注明细", null, false, "", List.of()));
                        blocks.addAll(financialData.financialDetails());
                    }
                    if (!finance && !financialData.debtRows().isEmpty()) {
                        blocks.add(ProspectusFinancialData.debtTable(financialData.debtRows()));
                    }
                    var excerpts = financialData.excerpts().getOrDefault(target, List.of());
                    try {
                        var disclosure = clientDraft.writeDisclosure(target, instruction, excerpts,
                            checkpoint.chapterRules().get(target), model, usage -> progress(id, token, usage));
                        if (!disclosure.isEmpty()) {
                            if (finance) blocks.add(new Block(target + "-disclosure", "heading",
                                financialData.financialDetails().isEmpty() ? "三、其他财务事项" : "四、其他财务事项",
                                null, false, "", List.of()));
                            blocks.addAll(disclosure);
                        }
                    } catch (RuntimeException error) {
                        if (!finance || financialData.facts().isEmpty()) throw error;
                        log.warn("Prospectus financial narrative {} unavailable ({})", id, error.getClass().getSimpleName());
                    }
                    if (blocks.isEmpty() || finance && blocks.size() == financialData.mainStatements().size()) {
                        blocks.add(new Block(target + "-pending", "text", "待补充", null, true, finance
                            ? "其他财务事项需要可核实的审计附注、债务、担保或受限资产台账"
                            : "需要发行人债券台账、发行结果或实际兑付公告", List.of()));
                    }
                    chapter = new Chapter(target, finance ? "第六章 发行人主要财务状况"
                        : "第七章 企业资信状况 — 发行人直接债务融资工具发行及偿还情况",
                        List.copyOf(blocks), false, row.materialRevision());
                }
                finalized.put(target, chapter);
                Chapter saved = chapter;
                String name = issuerName;
                String period = issuerPeriod;
                transaction.executeWithoutResult(status -> {
                    ProjectRow current = project(id, scope, true);
                    if (!token.equals(current.token()) || current.materialRevision() != checkpoint.sourceRevision()
                        || current.revision() != checkpoint.revision()) throw new ServiceException("任务状态或材料已更新");
                    if (request != null && saved.id().equals(ProspectusClientDraft.ISSUER) && !name.isBlank()) {
                        jdbc.update("UPDATE " + PROJECT + " SET name=?,period=? WHERE id=?", name,
                            period.isBlank() ? "报告期以材料为准" : period, id);
                    }
                    if (finalized.size() == targets.size()) {
                        List<Chapter> merged = mergeMaterialDraft(chapterList(current.draft()), finalized);
                        finishDraft(id, current, checkpoint, merged, finalized, elapsed(start));
                    } else {
                        var savedCheckpoint = new Checkpoint(checkpoint.revision(), checkpoint.sourceRevision(),
                            targets, List.copyOf(finalized.values()), checkpoint.skillId(), checkpoint.skillVersion(), checkpoint.chapterRules());
                        jdbc.update("UPDATE " + PROJECT + " SET job_checkpoint=?,job_progress=?,job_heartbeat=NOW(),job_elapsed_ms=? WHERE id=?",
                            JsonUtils.toJsonString(savedCheckpoint), finalized.size(), elapsed(start), id);
                    }
                });
            }
        } catch (Exception error) {
            log.warn("Prospectus client generation {} failed ({}) at {}", id, error.getClass().getSimpleName(),
                error.getStackTrace().length == 0 ? "unknown" : error.getStackTrace()[0]);
            failJob(id, token, error instanceof ServiceException ? bounded(error.getMessage(), 200)
                : "文档生成失败，材料已保留，可重试", elapsed(start));
        } finally {
            heartbeat.cancel(false);
        }
    }

    public long create(NewProject request) {
        if (request == null) throw new ServiceException("请填写项目资料");
        Scope scope = scope();
        String name = required(request.name(), 140, "请输入项目或发行人名称");
        String period = required(request.period(), 80, "请输入新一期报告期或发行期");
        ChatModelVo model = availableModel(request.modelId());
        return insert("INSERT INTO " + PROJECT + " (tenant_id,owner_id,name,period,model_id) VALUES (?,?,?,?,?)",
            scope.tenant(), scope.owner(), name, period, model.getId());
    }

    public ClientDetail clientDetail(long id) {
        assertClientProject(id);
        Detail detail = detail(id);
        return new ClientDetail(detail.project(), detail.revision(), detail.materials(), detail.job());
    }

    public Detail detail(long id) {
        Scope scope = scope();
        expire(id, scope);
        ProjectRow row = project(id, scope, false);
        jdbc.update("""
            UPDATE biz_prospectus_material SET state='FAILED',error_message='材料解析已中断，请重试'
            WHERE project_id=? AND active=1 AND state IN ('PENDING','PARSING')
              AND updated_at < NOW() - INTERVAL 18 MINUTE
            """, id);
        List<Asset> assets = jdbc.query("SELECT id,file_name,kind,state,error_message FROM " + MATERIAL
                + " WHERE project_id=? AND active=1 ORDER BY id",
            (rs, index) -> asset(rs), id);
        List<Chapter> chapters = row.draft() == null ? ProspectusScope.focus(chapterList(row.outline())).stream()
            .map(chapter -> new Chapter(chapter.id(), chapter.title(), List.of(), false, null)).toList()
            : chapterList(row.draft());
        return new Detail(row.summary(), row.revision(), row.materialRevision(), assets, chapters, row.job());
    }

    public void changeModel(long id, ChangeModel input) {
        if (input == null) throw new ServiceException("请选择撰写模型");
        ChatModelVo model = availableModel(input.modelId());
        Scope scope = scope();
        transaction.executeWithoutResult(status -> {
            requireIdle(project(id, scope, true));
            jdbc.update("UPDATE " + PROJECT + " SET model_id=? WHERE id=?", model.getId(), id);
        });
    }

    public long upload(long id, String kind, MultipartFile file) {
        Scope scope = scope();
        requireIdle(project(id, scope, false));
        boolean template = "TEMPLATE".equals(kind);
        if (!template && !"SOURCE".equals(kind)) throw new ServiceException("请选择材料用途");
        if (file == null || file.isEmpty() || file.getSize() > 100L * 1024 * 1024) {
            throw new ServiceException("请选择不超过 100 MB 的材料");
        }
        String name = required(file.getOriginalFilename(), 255, "材料文件名无效");
        name = name.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);
        String suffix = suffix(name);
        if (template && !".docx".equals(suffix)) throw new ServiceException("上期募集说明书模板请上传 DOCX 文件");
        if (!TYPES.contains(suffix)) throw new ServiceException("补充材料支持 PDF、Word、Excel、TXT 和 CSV");
        validateUpload(id, scope, template, false);
        Long ossId = oss.uploadFile(file).getOssId();
        String originalName = name;
        String token = UUID.randomUUID().toString();
        long materialId;
        try {
            materialId = Objects.requireNonNull(transaction.execute(status -> {
                validateUpload(id, scope, template, true);
                long assetId = insert("INSERT INTO " + MATERIAL +
                    " (project_id,oss_id,kind,file_name,parse_token) VALUES (?,?,?,?,?)",
                    id, ossId, kind, originalName, token);
                jdbc.update("UPDATE " + PROJECT + " SET source_revision=source_revision+1 WHERE id=?", id);
                return assetId;
            }));
        } catch (RuntimeException error) {
            try {
                oss.deleteFile(ossId);
            } catch (RuntimeException cleanup) {
                log.warn("Could not clean up prospectus object {}", ossId);
            }
            throw error;
        }
        queueMaterial(id, materialId, scope, token);
        return materialId;
    }

    private void validateUpload(long id, Scope scope, boolean template, boolean lock) {
        ProjectRow row = project(id, scope, lock);
        requireIdle(row);
        if (template && row.draft() != null) throw new ServiceException("已生成稿件的项目继续使用原上期模板");
        if (template && count(id, "kind='TEMPLATE'") > 0) throw new ServiceException("请先移除现有上期模板再上传");
    }

    public void archive(long projectId, long materialId) {
        Scope scope = scope();
        transaction.executeWithoutResult(status -> {
            ProjectRow row = project(projectId, scope, true);
            requireIdle(row);
            MaterialRow material = material(projectId, materialId, false);
            if ("TEMPLATE".equals(material.asset().kind()) && row.draft() != null) {
                throw new ServiceException("已生成稿件的项目须保留原上期模板");
            }
            jdbc.update("UPDATE " + MATERIAL + " SET active=0 WHERE project_id=? AND id=?", projectId, materialId);
            jdbc.update("UPDATE " + PROJECT + " SET source_revision=source_revision+1 WHERE id=?", projectId);
            if ("TEMPLATE".equals(material.asset().kind())) {
                jdbc.update("UPDATE " + PROJECT + " SET outline=NULL WHERE id=?", projectId);
            }
        });
    }

    public void retryMaterial(long projectId, long materialId) {
        Scope scope = scope();
        String token = UUID.randomUUID().toString();
        transaction.executeWithoutResult(status -> {
            requireIdle(project(projectId, scope, true));
            material(projectId, materialId, false);
            int changed = jdbc.update("UPDATE " + MATERIAL +
                    " SET state='PENDING',error_message=NULL,parse_token=? WHERE project_id=? AND id=? AND active=1 AND state='FAILED'",
                token, projectId, materialId);
            if (changed != 1) throw new ServiceException("只有解析失败的材料可以重试");
            jdbc.update("UPDATE " + PROJECT + " SET source_revision=source_revision+1 WHERE id=?", projectId);
        });
        queueMaterial(projectId, materialId, scope, token);
    }

    public void downloadMaterial(long projectId, long materialId, HttpServletResponse response) throws IOException {
        project(projectId, scope(), false);
        oss.downloadFile(material(projectId, materialId, true).ossId(), response);
    }

    private void queueMaterial(long projectId, long materialId, Scope scope, String token) {
        try {
            materialWorkers.execute(() -> TenantHelper.dynamic(scope.tenant(), () -> parseMaterial(projectId, materialId, scope, token)));
        } catch (RejectedExecutionException error) {
            failMaterial(projectId, materialId, token, "当前任务较多，请稍后重试");
        }
    }

    private void parseMaterial(long projectId, long materialId, Scope scope, String token) {
        try {
            int claimed = jdbc.update("UPDATE " + MATERIAL +
                    " SET state='PARSING' WHERE id=? AND project_id=? AND parse_token=? AND active=1 AND state='PENDING'",
                materialId, projectId, token);
            if (claimed == 0) return;
            MaterialRow material = material(projectId, materialId, false);
            byte[] bytes = oss.downloadBytes(material.ossId());
            boolean template = "TEMPLATE".equals(material.asset().kind());
            List<Chapter> outline = template ? documents.outline(bytes) : List.of();
            byte[] fingerprint = template ? null : DigestUtils.sha256(bytes);
            boolean indexMaterial = !template && (isClientProject(projectId, scope) || count(projectId, "kind='TEMPLATE'") == 0);
            CachedParse cached = template ? null : cachedPassages(scope, material, fingerprint);
            ProspectusClientData.Index index = indexMaterial && cached != null ? readIndex(cached.compact()) : null;
            List<Passage> passages = List.of();
            if (!template && cached == null) {
                passages = documents.parse(suffix(material.asset().name()), bytes);
                if (passages.isEmpty()) throw new ServiceException("未提取到可使用的文字，需上传清晰的材料");
            } else if (indexMaterial && index == null) {
                passages = JsonUtils.parseObject(cached.passages(), PASSAGES);
            }
            String result = cached == null ? JsonUtils.toJsonString(passages) : cached.passages();
            String compact = indexMaterial ? JsonUtils.toJsonString(index == null ? ProspectusClientData.index(passages) : index) : null;
            transaction.executeWithoutResult(status -> {
                project(projectId, scope, true);
                int done = jdbc.update("UPDATE " + MATERIAL +
                        " SET state='READY',passages=?,content_sha256=?,client_data=?,error_message=NULL WHERE id=? AND project_id=? AND parse_token=? AND active=1 AND state='PARSING'",
                    result, fingerprint, compact, materialId, projectId, token);
                if (done == 1 && template) {
                    jdbc.update("UPDATE " + PROJECT + " SET outline=? WHERE id=?", JsonUtils.toJsonString(outline), projectId);
                }
            });
        } catch (Exception error) {
            log.warn("Prospectus material {} failed ({})", materialId, error.getClass().getSimpleName());
            failMaterial(projectId, materialId, token, error instanceof ServiceException
                ? error.getMessage() : "材料解析失败，请检查文件或重新上传");
        }
    }

    private record CachedParse(String passages, String compact) { }

    private boolean isClientProject(long id, Scope scope) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT client_request IS NOT NULL FROM " + PROJECT
            + " WHERE id=? AND tenant_id=? AND owner_id=?", Boolean.class, id, scope.tenant(), scope.owner()));
    }

    private CachedParse cachedPassages(Scope scope, MaterialRow material, byte[] fingerprint) {
        String suffix = suffix(material.asset().name());
        String readySources = """
            FROM biz_prospectus_material m JOIN biz_prospectus_project p ON p.id=m.project_id
            WHERE p.tenant_id=? AND p.owner_id=? AND m.kind='SOURCE' AND m.active=1 AND m.state='READY'
              AND m.passages IS NOT NULL AND JSON_LENGTH(m.passages)>0
            """;
        CachedParse match = jdbc.query("SELECT m.passages,m.client_data " + readySources + """
              AND m.content_sha256=? AND LOWER(RIGHT(m.file_name,?))=?
            LIMIT 1
            """, (rs, i) -> new CachedParse(rs.getString(1), rs.getString(2)),
            scope.tenant(), scope.owner(), fingerprint, suffix.length(), suffix)
            .stream().findFirst().orElse(null);
        if (match != null) {
            log.debug("Reusing fingerprinted prospectus material {}", material.asset().id());
            return match;
        }

        // Files parsed before the cache migration can be reused after verifying the stored bytes.
        List<MaterialRow> previous = jdbc.query("""
            SELECT m.id,m.file_name,m.kind,m.state,m.error_message,m.oss_id,m.passages
            """ + readySources + """
              AND m.content_sha256 IS NULL AND m.file_name=? AND LOWER(RIGHT(m.file_name,?))=?
            ORDER BY m.updated_at DESC,m.id DESC LIMIT 1
            """, (rs, i) -> new MaterialRow(asset(rs), rs.getLong("oss_id"), rs.getString("passages")),
            scope.tenant(), scope.owner(), material.asset().name(), suffix.length(), suffix);
        if (!previous.isEmpty()) {
            MaterialRow old = previous.get(0);
            try {
                if (Arrays.equals(fingerprint, DigestUtils.sha256(oss.downloadBytes(old.ossId())))) {
                    jdbc.update("UPDATE " + MATERIAL + " SET content_sha256=?,updated_at=updated_at WHERE id=? AND state='READY'",
                        fingerprint, old.asset().id());
                    return new CachedParse(old.passages(), null);
                }
            } catch (IOException | RuntimeException error) {
                log.debug("Could not read the previous prospectus material {}", old.asset().id());
            }
        }
        return null;
    }

    private void failMaterial(long projectId, long materialId, String token, String message) {
        jdbc.update("UPDATE " + MATERIAL +
                " SET state='FAILED',error_message=? WHERE id=? AND project_id=? AND parse_token=? AND active=1",
            bounded(message, 400), materialId, projectId, token);
    }

    public List<ProspectusSkill.Choice> skillChoices() {
        return skill.choices().stream().filter(choice -> ProspectusImportedSkills.LATEST.equals(choice.id())).toList();
    }

    private byte[] templateBytes(long id) throws IOException {
        Long ossId = jdbc.query("SELECT oss_id FROM " + MATERIAL
                + " WHERE project_id=? AND active=1 AND kind='TEMPLATE' AND state='READY'",
            (rs, index) -> rs.getLong(1), id).stream().findFirst()
            .orElseThrow(() -> new ServiceException("请先上传并解析上期模板"));
        return oss.downloadBytes(ossId);
    }

    private List<Chapter> scopedLayout(long id, String skillId) {
        try {
            return documents.scopedChapters(templateBytes(id), skillId);
        } catch (IOException error) {
            throw new ServiceException("无法读取模板中的 Skill 对应章节");
        }
    }

    public void generate(long id, Rewrite input) {
        Scope scope = scope();
        String requestedSkill = input == null || input.skillId() == null ? "default" : input.skillId();
        boolean resume = input != null && input.resume();
        List<String> selected = input == null || input.chapters() == null ? List.of() : input.chapters();
        if (!resume && "default".equals(requestedSkill) && selected.equals(List.of(ProspectusClientDraft.RISK))) {
            startMaterialDraft(id, scope, null, false, List.of("二"));
            return;
        }
        if (resume || MATERIALS_ONLY_SKILL.equals(requestedSkill) || "default".equals(requestedSkill)) {
            ProjectRow current = project(id, scope, false);
            boolean retryMaterialDraft = resume && current.checkpoint() != null
                && ProspectusClientDraft.MODE.equals(current.checkpoint().skillId());
            boolean startWithoutTemplate = !resume && (MATERIALS_ONLY_SKILL.equals(requestedSkill)
                || count(id, "kind='TEMPLATE'") == 0);
            if (retryMaterialDraft || startWithoutTemplate) {
                startMaterialDraft(id, scope, null, retryMaterialDraft, selected);
                return;
            }
        }
        expire(id, scope);
        if (!resume && "default".equals(requestedSkill) && selected.isEmpty()
            && skill.choices().stream().anyMatch(option -> ProspectusImportedSkills.LATEST.equals(option.id()))) {
            requestedSkill = ProspectusImportedSkills.LATEST;
        }
        ProspectusSkill.Choice choice = resume ? null : skill.choice(requestedSkill);
        String skillId = choice == null ? "default" : choice.scope();
        String token = UUID.randomUUID().toString();
        Checkpoint checkpoint = transaction.execute(status -> {
            ProjectRow row = project(id, scope, true);
            requireIdle(row);
            List<Chapter> outline = chapterList(row.outline());
            if (outline.isEmpty()) throw new ServiceException("请先上传上期募集说明书并等待模板解析完成");
            List<Chapter> layout = ProspectusScope.focus(outline);
            if (!resume && "default".equals(skillId) && layout.size() != ProspectusScope.NUMBERS.size()) {
                throw new ServiceException("模板未识别到全部四处重点披露，请检查第二、五、六、七章及其小节标题");
            }
            if (count(id, "state<>'READY'") != 0) throw new ServiceException("请等待材料解析完成，或重试、移除解析失败的材料");
            String effectiveSkill = resume && row.checkpoint() != null ? row.checkpoint().skillId() : skillId;
            if ("renewal".equals(effectiveSkill)) requireRenewalReports(id);
            ChatModelVo model = availableModel(row.summary().modelId());
            if (!configured(model, isGateway(model) ? documents.gatewayModels() : List.of())) {
                throw new ServiceException("所选模型未配置调用信息，请到模型管理完成配置");
            }
            if (input != null && input.resume()) {
                if (!row.job().canResume()) throw new ServiceException("没有可继续的任务，或材料与稿件已更新");
                Checkpoint saved = row.checkpoint();
                beginJob(id, token, saved, row.job().tokens(), row.job().elapsedMs());
                return saved;
            }
            if (!"default".equals(skillId)) {
                List<Chapter> sections = scopedLayout(id, skillId);
                Map<String, String> chapterRules = null;
                if (ProspectusImportedSkills.LATEST.equals(skillId)) {
                    sections = selectLatestChapters(sections, selected);
                    if (count(id, "kind='SOURCE' AND state='READY'") == 0) {
                        throw new ServiceException("请至少上传一份本期底稿");
                    }
                    chapterRules = skill.latestRules(sections, choice.version());
                } else {
                    if (!selected.isEmpty()) throw new ServiceException("专项 Skill 已指定撰写范围");
                    skill.scopedRules(skillId, choice.version());
                }
                Checkpoint fresh = new Checkpoint(row.revision(), row.materialRevision(), sections.stream().map(Chapter::id).toList(),
                    List.of(), skillId, choice.version(), chapterRules);
                beginJob(id, token, fresh, 0, 0);
                return fresh;
            }
            Set<String> chosen = new HashSet<>(selected);
            List<String> resolved = layout.stream().map(Chapter::id).filter(c -> chosen.isEmpty() || chosen.contains(c)).toList();
            if (resolved.isEmpty() || (!chosen.isEmpty() && resolved.size() != chosen.size())) {
                throw new ServiceException("请选择有效章节");
            }
            boolean hasDefaultDraft = chapterList(row.draft()).stream()
                .anyMatch(chapter -> !ProspectusDocuments.scopedId(chapter.id()));
            if (!hasDefaultDraft && resolved.size() != layout.size()) {
                throw new ServiceException("请先生成整篇初稿");
            }
            if (hasDefaultDraft && selected.isEmpty()) {
                throw new ServiceException("已有初稿，请明确选择要重写的章节");
            }
            Checkpoint fresh = new Checkpoint(row.revision(), row.materialRevision(), resolved, List.of(),
                skillId, choice.version(), null);
            beginJob(id, token, fresh, 0, 0);
            return fresh;
        });
        long submitted = System.nanoTime();
        GenerationBudget budget = GenerationBudget.forSkill(checkpoint.skillId(), chapterWorkers.getCorePoolSize(),
            checkpoint.target().size() - checkpoint.completed().size());
        var stop = heartbeats.schedule(() -> failJob(id, token, "任务达到时间上限，可继续生成",
            elapsed(submitted)), budget.stopSeconds(), TimeUnit.SECONDS);
        try {
            workers.execute(() -> TenantHelper.dynamic(scope.tenant(), () -> dispatch(id, scope, token, checkpoint, submitted, budget)));
        } catch (RejectedExecutionException error) {
            stop.cancel(false);
            failJob(id, token, "当前任务较多，可继续生成", 0);
        }
    }

    static List<Chapter> selectLatestChapters(List<Chapter> layout, List<String> selected) {
        List<String> numbers = selected.isEmpty() ? ProspectusScope.NUMBERS : selected;
        Set<String> chosen = new HashSet<>(numbers);
        if (!ProspectusScope.NUMBERS.containsAll(chosen) || chosen.size() != numbers.size()) {
            throw new ServiceException("请选择第二、五、六或七章");
        }
        List<Chapter> targets = layout.stream().filter(chapter -> chosen.contains(ProspectusScope.number(chapter))).toList();
        var found = targets.stream().map(ProspectusScope::number).distinct().toList();
        if (found.size() != targets.size()) throw new ServiceException("模板中存在重复的目标章节");
        if (found.size() != chosen.size()) {
            String missing = numbers.stream().filter(number -> !found.contains(number))
                .map(number -> "第" + number + "章").collect(java.util.stream.Collectors.joining("、"));
            throw new ServiceException("模板未识别到" + missing + "的目标小节或完整正文");
        }
        return targets;
    }

    private void beginJob(long id, String token, Checkpoint checkpoint, long tokens, long elapsedMs) {
        jdbc.update("""
            UPDATE biz_prospectus_project SET job_state='RUNNING',job_token=?,job_progress=?,
              job_total=?,job_message=?,job_heartbeat=NOW(),job_tokens=?,job_elapsed_ms=?,job_checkpoint=?
            WHERE id=?
            """, token, checkpoint.completed().size(), checkpoint.target().size(),
            ProspectusClientDraft.MODE.equals(checkpoint.skillId())
                ? (checkpoint.target().contains(ProspectusClientDraft.ISSUER) ? "正在撰写第五章发行人基本情况" : "正在撰写第二章风险提示及说明")
                : "并行撰写章节",
            tokens, elapsedMs,
            JsonUtils.toJsonString(checkpoint), id);
    }

    private void dispatch(long id, Scope scope, String token, Checkpoint checkpoint, long started, GenerationBudget budget) {
        long previousElapsed = 0;
        try {
            ProjectRow row = project(id, scope, false);
            previousElapsed = row.job().elapsedMs();
            if (!token.equals(row.token())) return;
            long elapsedBeforeRun = previousElapsed;
            ChatModelVo model = availableModel(row.summary().modelId());
            List<Source> evidence = sources(id);
            List<ProspectusWriter.IndexedSource> sources = writer.index(evidence);
            boolean renewal = "renewal".equals(checkpoint.skillId());
            var renewalDraft = renewal ? new ProspectusRenewal(evidence) : null;
            Set<String> completed = new HashSet<>();
            checkpoint.completed().forEach(chapter -> completed.add(chapter.id()));
            boolean scoped = checkpoint.skillId() != null && !"default".equals(checkpoint.skillId());
            List<Chapter> layout = scoped ? scopedLayout(id, checkpoint.skillId())
                : ProspectusScope.focus(chapterList(row.outline()));
            boolean latest = ProspectusImportedSkills.LATEST.equals(checkpoint.skillId());
            String selectedRules = scoped && !latest ? skill.scopedRules(checkpoint.skillId(), checkpoint.skillVersion()) : null;
            ProspectusSkill.Rules rules = scoped ? null : checkpoint.skillVersion() == null
                ? skill.active() : skill.rules(checkpoint.skillVersion());
            var heartbeat = heartbeats.scheduleWithFixedDelay(() -> {
                try {
                    jdbc.update("UPDATE " + PROJECT + " SET job_heartbeat=NOW() WHERE id=? AND job_token=?", id, token);
                } catch (RuntimeException error) {
                    log.warn("Prospectus heartbeat {} failed ({})", id, error.getClass().getSimpleName());
                }
            }, 10, 10, TimeUnit.SECONDS);
            long modelDeadline = started + TimeUnit.SECONDS.toNanos(budget.modelSeconds());
            long publishDeadline = started + TimeUnit.SECONDS.toNanos(budget.publishSeconds());
            var scheduledPublication = heartbeats.schedule(() -> {
                try {
                    if (latest) failJob(id, token, "撰写超时，可继续生成剩余章节", elapsedBeforeRun + elapsed(started));
                    else publishPending(id, scope, token, layout, renewalDraft, elapsedBeforeRun + elapsed(started));
                } catch (RuntimeException error) {
                    generationFailed(id, token, error, elapsedBeforeRun + elapsed(started));
                }
            }, Math.max(0, publishDeadline - System.nanoTime()), TimeUnit.NANOSECONDS);
            List<CompletableFuture<Void>> tasks = new ArrayList<>();
            for (Chapter chapter : layout) {
                if (!checkpoint.target().contains(chapter.id()) || completed.contains(chapter.id())) continue;
                String chapterRule = latest ? checkpoint.chapterRules().get(chapter.id())
                    : scoped ? selectedRules : rules.forChapter(ProspectusScope.number(chapter));
                if (chapterRule == null) throw new ServiceException("生成任务缺少章节 Skill 规则");
                try {
                    tasks.add(CompletableFuture.runAsync(() -> TenantHelper.dynamic(scope.tenant(), () -> {
                        progress(id, token, 0);
                        if (latest && "七".equals(ProspectusScope.number(chapter))) {
                            var snapshot = ProspectusChapterSeven.read(evidence);
                            Chapter debt = snapshot == null ? null : ProspectusChapterSeven.fill(chapter, snapshot, row.materialRevision());
                            if (debt != null) {
                                if (chapterRule.contains("\nSkill draft-cn-bond-chapter-seven-debt · V")
                                    && !debt.omittedBlockIds().isEmpty()) {
                                    var ledger = evidence.stream().filter(source -> snapshot.refs()
                                        .contains(source.fileName() + " · " + source.location())).toList();
                                    try {
                                        var supplement = clientDraft.writeDisclosure(ProspectusClientDraft.DEBT,
                                            "按本章规则补充一段有证据的境内债券说明，限于上传清单范围，避免重复主表。"
                                                + "不要推断合并范围、境外债或实际兑付状态。",
                                            ledger, chapterRule, model, usage -> progress(id, token, usage));
                                        if (!supplement.isEmpty()) debt = ProspectusChapterSeven.withSupplement(debt, chapter, supplement.get(0));
                                    } catch (RuntimeException error) {
                                        log.warn("Prospectus debt supplement {} unavailable ({})", id, error.getClass().getSimpleName());
                                    }
                                }
                                saveChapter(id, scope, token, debt, layout, elapsedBeforeRun + elapsed(started));
                                return;
                            }
                        }
                        String period = renewal ? "2025年发行；财务报告期为2023、2024年度" : row.summary().period();
                        Chapter prepared = chapter;
                        Set<String> structured = renewal ? ProspectusStatements.tableBlocks(chapter) : Set.of();
                        if (latest && "六".equals(ProspectusScope.number(chapter))) {
                            var finance = new ProspectusChapterSix(evidence, period);
                            period = finance.period();
                            prepared = finance.prepare(chapter);
                            structured = prepared.blocks().stream().filter(ProspectusChapterSix::structured).map(Block::id)
                                .collect(java.util.stream.Collectors.toSet());
                        }
                        Chapter written = writer.write(row.summary().name(), period, prepared,
                            row.materialRevision(), model, sources, chapterRule,
                            usage -> progress(id, token, usage), modelDeadline,
                            structured,
                            (done, total) -> batchProgress(id, token, chapter.title(), done, total));
                        if (renewal) written = renewalDraft.apply(chapter, written);
                        saveChapter(id, scope, token, written, layout, elapsedBeforeRun + elapsed(started));
                    }), chapterWorkers));
                } catch (RejectedExecutionException error) {
                    tasks.add(CompletableFuture.failedFuture(error));
                }
            }
            CompletableFuture.allOf(tasks.toArray(CompletableFuture[]::new)).whenComplete((ignored, error) -> {
                heartbeat.cancel(false);
                if (error != null) {
                    try {
                        if (latest) generationFailed(id, token, error, elapsedBeforeRun + elapsed(started));
                        else publishPending(id, scope, token, layout, renewalDraft, elapsedBeforeRun + elapsed(started));
                    } catch (RuntimeException failure) {
                        generationFailed(id, token, failure, elapsedBeforeRun + elapsed(started));
                    }
                }
                scheduledPublication.cancel(false);
            });
        } catch (Exception error) {
            generationFailed(id, token, error, previousElapsed + elapsed(started));
        }
    }

    private void generationFailed(long id, String token, Throwable error, long elapsedMs) {
        log.warn("Prospectus generation {} failed ({})", id, error.getClass().getSimpleName());
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ProspectusWriter.DraftFailure) {
                failJob(id, token, cause.getMessage(), elapsedMs);
                return;
            }
        }
        failJob(id, token, "部分章节未完成，可继续生成", elapsedMs);
    }

    private void saveChapter(long id, Scope scope, String token, Chapter written, List<Chapter> layout, long elapsedMs) {
        transaction.executeWithoutResult(status -> {
            ProjectRow row = project(id, scope, true);
            if (!token.equals(row.token()) || !"RUNNING".equals(row.job().state())) return;
            Checkpoint checkpoint = row.checkpoint();
            if (checkpoint.revision() != row.revision() || checkpoint.sourceRevision() != row.materialRevision()) {
                throw new ServiceException("材料或稿件已更新");
            }
            Map<String, Chapter> completed = new HashMap<>();
            checkpoint.completed().forEach(chapter -> completed.put(chapter.id(), chapter));
            completed.put(written.id(), written);
            if (completed.size() < checkpoint.target().size()) {
                Checkpoint updated = new Checkpoint(checkpoint.revision(), checkpoint.sourceRevision(),
                    checkpoint.target(), List.copyOf(completed.values()), checkpoint.skillId(), checkpoint.skillVersion(),
                    checkpoint.chapterRules());
                jdbc.update("""
                    UPDATE biz_prospectus_project SET job_checkpoint=?,job_progress=?,job_heartbeat=NOW(),job_elapsed_ms=?
                    WHERE id=?
                    """, JsonUtils.toJsonString(updated), completed.size(), elapsedMs, id);
                return;
            }
            finishDraft(id, row, checkpoint, layout, completed, elapsedMs);
        });
    }

    private void publishPending(long id, Scope scope, String token, List<Chapter> layout,
                                ProspectusRenewal renewal, long elapsedMs) {
        transaction.executeWithoutResult(status -> {
            ProjectRow row = project(id, scope, true);
            if (!token.equals(row.token()) || !"RUNNING".equals(row.job().state())) return;
            Checkpoint checkpoint = row.checkpoint();
            Map<String, Chapter> completed = new HashMap<>();
            checkpoint.completed().forEach(chapter -> completed.put(chapter.id(), chapter));
            for (Chapter chapter : layout) {
                if (checkpoint.target().contains(chapter.id())) {
                    completed.computeIfAbsent(chapter.id(), ignored -> {
                        Chapter pending = writer.pending(chapter, row.materialRevision());
                        return renewal == null ? pending : renewal.apply(chapter, pending);
                    });
                }
            }
            finishDraft(id, row, checkpoint, layout, completed, elapsedMs);
        });
    }

    private void finishDraft(long id, ProjectRow row, Checkpoint checkpoint, List<Chapter> layout,
                             Map<String, Chapter> completed, long elapsedMs) {
        List<Chapter> previous = chapterList(row.draft());
        List<Chapter> merged = new ArrayList<>();
        boolean full = "full".equals(checkpoint.skillId()) || "renewal".equals(checkpoint.skillId());
        if (ProspectusClientDraft.MODE.equals(checkpoint.skillId())) {
            layout.stream().map(chapter -> completed.getOrDefault(chapter.id(), chapter)).forEach(merged::add);
        } else if (full) {
            layout.stream().map(chapter -> completed.get(chapter.id())).forEach(merged::add);
        } else if (ProspectusImportedSkills.LATEST.equals(checkpoint.skillId())) {
            merged.addAll(mergeLatest(previous, layout, completed));
        } else {
            Set<String> existing = new HashSet<>();
            for (Chapter chapter : previous) {
                Chapter rewritten = completed.get(chapter.id());
                if (rewritten != null && ProspectusDocuments.scopedId(chapter.id())) continue;
                merged.add(mergeSection(chapter, rewritten));
                existing.add(chapter.id());
            }
            layout.stream().filter(chapter -> !existing.contains(chapter.id())).map(chapter -> completed.get(chapter.id()))
                .filter(java.util.Objects::nonNull).forEach(merged::add);
        }
        String snapshot = JsonUtils.toJsonString(merged);
        jdbc.update("""
            INSERT INTO biz_prospectus_draft_history(project_id,revision,elapsed_ms,draft)
            VALUES (?,?,?,?)
            """, id, row.revision() + 1, elapsedMs, snapshot);
        jdbc.update("""
            UPDATE biz_prospectus_project SET draft=?,revision=revision+1,job_state='READY',job_token=NULL,
              job_checkpoint=NULL,job_progress=?,job_message=?,job_elapsed_ms=? WHERE id=?
            """, snapshot, completed.size(),
            completed.values().stream().flatMap(chapter -> chapter.blocks().stream()).anyMatch(Block::missing)
                ? "初稿已保存，部分字段待补充" : "撰写完成", elapsedMs, id);
    }

    private void batchProgress(long id, String token, String chapter, int done, int total) {
        jdbc.update("UPDATE " + PROJECT + " SET job_message=? WHERE id=? AND job_token=? AND job_state='RUNNING'",
            bounded(chapter + " · 已处理 " + done + "/" + total + " 批", 400), id, token);
    }

    static List<Chapter> mergeLatest(List<Chapter> previous, List<Chapter> layout, Map<String, Chapter> completed) {
        Map<String, Chapter> byNumber = new HashMap<>();
        completed.values().forEach(chapter -> byNumber.put(ProspectusScope.number(chapter), chapter));
        Set<String> fullNumbers = new HashSet<>();
        for (Chapter chapter : previous) {
            if (chapter.id().startsWith("skill-full-") || chapter.id().startsWith("skill-renewal-")) {
                fullNumbers.add(ProspectusScope.number(chapter));
            }
        }
        List<Chapter> merged = new ArrayList<>();
        Set<String> applied = new HashSet<>();
        for (Chapter chapter : previous) {
            String number = ProspectusScope.number(chapter);
            Chapter rewritten = byNumber.get(number);
            if (rewritten == null) {
                merged.add(chapter);
            } else if ("六".equals(number)) {
                if (applied.add(number)) merged.add(rewritten);
            } else if (chapter.id().startsWith("skill-full-") || chapter.id().startsWith("skill-renewal-")) {
                merged.add(mergeSection(chapter, rewritten));
                applied.add(number);
            } else if (!fullNumbers.contains(number) && chapter.id().equals(rewritten.id())) {
                merged.add(rewritten);
                applied.add(number);
            } else if (ProspectusDocuments.scopedId(chapter.id()) && !chapter.id().startsWith("skill-backfill-")) {
                merged.add(chapter);
            }
        }
        layout.stream().map(chapter -> completed.get(chapter.id())).filter(Objects::nonNull)
            .filter(chapter -> !applied.contains(ProspectusScope.number(chapter))).forEach(merged::add);
        if (merged.stream().allMatch(chapter -> ProspectusScope.NUMBERS.contains(ProspectusScope.number(chapter)))) {
            merged.sort(java.util.Comparator.comparingInt(chapter -> ProspectusScope.NUMBERS.indexOf(ProspectusScope.number(chapter))));
        }
        return merged;
    }

    private static Chapter mergeSection(Chapter previous, Chapter rewritten) {
        if (rewritten == null || (previous.id().equals(rewritten.id()) && previous.title().equals(rewritten.title()))) {
            return rewritten == null ? previous : rewritten;
        }
        Map<String, Block> updated = new HashMap<>();
        rewritten.blocks().forEach(block -> updated.put(block.id(), block));
        List<Block> blocks = previous.blocks().stream()
            .map(block -> updated.getOrDefault(block.id(), block)).toList();
        return new Chapter(previous.id(), previous.title(), blocks, false, rewritten.sourceRevision(), rewritten.omittedBlockIds());
    }

    private void progress(long id, String token, long tokens) {
        int changed = jdbc.update("""
            UPDATE biz_prospectus_project SET job_heartbeat=NOW(),job_tokens=job_tokens+?
            WHERE id=? AND job_token=? AND job_state='RUNNING'
            """, tokens, id, token);
        if (changed == 0) throw new ServiceException("任务已结束或失效");
    }

    private void failJob(long id, String token, String message, long elapsed) {
        jdbc.update("UPDATE " + PROJECT +
                " SET job_state='FAILED',job_token=NULL,job_message=?,job_elapsed_ms=? WHERE id=? AND job_token=?",
            bounded(message, 400), elapsed, id, token);
    }

    private List<ProspectusClientData.Material> clientMaterials(long id) {
        record Stored(long id, String name, String compact) { }
        List<Stored> rows = jdbc.query("""
            SELECT id,file_name,client_data FROM biz_prospectus_material
            WHERE project_id=? AND active=1 AND kind='SOURCE' AND state='READY'
            ORDER BY id
            """, (rs, i) -> new Stored(rs.getLong(1), rs.getString(2), rs.getString(3)), id);
        List<ProspectusClientData.Material> result = new ArrayList<>();
        for (Stored row : rows) {
            ProspectusClientData.Index index = readIndex(row.compact());
            if (index == null) {
                String stored = jdbc.queryForObject("SELECT passages FROM " + MATERIAL + " WHERE project_id=? AND id=?",
                    String.class, id, row.id());
                List<Passage> pages = JsonUtils.parseObject(stored, PASSAGES);
                if (pages == null || pages.isEmpty()) continue;
                index = ProspectusClientData.index(pages);
                jdbc.update("UPDATE " + MATERIAL + " SET client_data=?,updated_at=updated_at WHERE id=? AND project_id=? AND active=1 AND state='READY'",
                    JsonUtils.toJsonString(index), row.id(), id);
            }
            result.add(new ProspectusClientData.Material(row.id(), row.name(), index));
        }
        return result;
    }

    private ProspectusClientData.Index readIndex(String compact) {
        if (compact == null) return null;
        try {
            ProspectusClientData.Index index = JsonUtils.parseObject(compact, ProspectusClientData.Index.class);
            return index != null && index.current() ? index : null;
        } catch (RuntimeException invalidIndex) {
            // Original passages allow regeneration after index schema changes.
            return null;
        }
    }

    private List<Source> sources(long id) {
        List<MaterialRow> rows = jdbc.query("SELECT id,file_name,kind,state,error_message,oss_id,passages FROM " + MATERIAL
                + " WHERE project_id=? AND active=1 AND kind='SOURCE' AND state='READY' ORDER BY id DESC",
            (rs, position) -> new MaterialRow(asset(rs), rs.getLong("oss_id"), rs.getString("passages")), id);
        List<Source> result = new ArrayList<>();
        for (MaterialRow row : rows) {
            List<Passage> passages = JsonUtils.parseObject(row.passages(), PASSAGES);
            for (int i = 0; i < passages.size(); i++) {
                Passage passage = passages.get(i);
                result.add(new Source("M" + row.asset().id() + "-" + (i + 1), row.asset().name(),
                    passage.location() + ("ocr".equals(passage.method()) || passage.method().contains(":ocr") ? "（OCR）" : ""),
                    passage.text()));
            }
        }
        return result;
    }

    private void requireRenewalReports(long id) {
        List<String> missing = List.of("2023", "2024").stream()
            .filter(year -> count(id, "kind='SOURCE' AND state='READY' AND JSON_LENGTH(passages)>0"
                + " AND file_name LIKE '%" + year + "年度经审计%.pdf'") == 0)
            .toList();
        if (!missing.isEmpty()) {
            throw new ServiceException("2025续发全文缺少可用的" + String.join("、", missing)
                + "年度经审计财务报告，请上传并等待解析后再生成");
        }
    }

    public void edit(long id, String chapterId, Edit input) {
        if (input == null || input.blocks() == null) throw new ServiceException("请提交已编辑的章节");
        mutate(id, chapterId, input.revision(), original -> {
            Map<String, EditedBlock> edits = new HashMap<>();
            for (EditedBlock block : input.blocks()) {
                if (block == null || block.id() == null || edits.put(block.id(), block) != null) {
                    throw new ServiceException("章节内容格式无效");
                }
            }
            List<Block> blocks = new ArrayList<>();
            for (Block block : original.blocks()) {
                if (block.heading()) {
                    blocks.add(block);
                    continue;
                }
                EditedBlock edit = edits.remove(block.id());
                if (edit == null) throw new ServiceException("章节内容不完整");
                if (block.table()) {
                    List<List<String>> rows = edit.rows();
                    int columns = block.rows().stream().mapToInt(List::size).max().orElse(1);
                    if (rows == null || rows.isEmpty() || rows.size() > Math.max(1000, block.rows().size())
                        || rows.stream().anyMatch(r -> r == null || r.isEmpty() || r.size() > columns
                            || r.stream().anyMatch(cell -> cell == null || cell.length() > 5000))) {
                        throw new ServiceException("表格内容超出允许范围");
                    }
                    blocks.add(new Block(block.id(), block.kind(), "", rows, block.missing(), block.note(), block.sources()));
                } else {
                    String text = required(edit.text(), 30_000, "正文须为 1–30000 字");
                    blocks.add(new Block(block.id(), block.kind(), text, null, block.missing(), block.note(), block.sources()));
                }
            }
            if (!edits.isEmpty()) throw new ServiceException("章节含无效的编辑项");
            return new Chapter(original.id(), original.title(), blocks, false, original.sourceRevision(), original.omittedBlockIds());
        });
    }

    public void review(long id, String chapterId, Review input) {
        if (input == null) throw new ServiceException("请提交审核结果");
        mutate(id, chapterId, input.revision(), original -> new Chapter(original.id(), original.title(),
            original.blocks(), input.reviewed(), original.sourceRevision(), original.omittedBlockIds()));
    }

    public int reviewAll(long id, int revision) {
        Scope scope = scope();
        return transaction.execute(status -> {
            ProjectRow row = project(id, scope, true);
            requireIdle(row);
            if (row.revision() != revision) throw new ServiceException("稿件版本已更新，请刷新后重试");
            List<Chapter> updated = new ArrayList<>(chapterList(row.draft()));
            if (updated.isEmpty()) throw new ServiceException("请先生成草稿");
            int count = 0;
            for (int i = 0; i < updated.size(); i++) {
                Chapter chapter = updated.get(i);
                if (chapter.reviewed()) continue;
                updated.set(i, new Chapter(chapter.id(), chapter.title(), chapter.blocks(), true, chapter.sourceRevision(), chapter.omittedBlockIds()));
                count++;
            }
            if (count > 0) {
                jdbc.update("UPDATE " + PROJECT + " SET draft=?,revision=revision+1 WHERE id=?",
                    JsonUtils.toJsonString(updated), id);
            }
            return count;
        });
    }

    private void mutate(long id, String chapterId, int revision, java.util.function.UnaryOperator<Chapter> action) {
        Scope scope = scope();
        transaction.executeWithoutResult(status -> {
            ProjectRow row = project(id, scope, true);
            requireIdle(row);
            if (row.revision() != revision) throw new ServiceException("稿件版本已更新，请刷新后重试");
            List<Chapter> updated = new ArrayList<>(chapterList(row.draft()));
            for (int i = 0; i < updated.size(); i++) {
                if (!chapterId.equals(updated.get(i).id())) continue;
                updated.set(i, action.apply(updated.get(i)));
                jdbc.update("UPDATE " + PROJECT + " SET draft=?,revision=revision+1 WHERE id=?",
                    JsonUtils.toJsonString(updated), id);
                return;
            }
            throw new ServiceException("请先生成该章节");
        });
    }

    public record DraftVersion(int revision, Long elapsedMs, String createdAt) { }
    public record DraftPreview(DraftVersion version, List<Chapter> chapters) { }

    public List<DraftVersion> history(long id) {
        project(id, scope(), false);
        return jdbc.query("""
            SELECT revision, elapsed_ms, created_at FROM biz_prospectus_draft_history
            WHERE project_id=? ORDER BY revision DESC
            """, (rs, index) -> new DraftVersion(rs.getInt("revision"), rs.getObject("elapsed_ms", Long.class),
                rs.getTimestamp("created_at").toLocalDateTime().toString()), id);
    }

    public DraftPreview historicalDraft(long id, int revision) {
        project(id, scope(), false);
        return jdbc.query("""
            SELECT revision, elapsed_ms, created_at, draft FROM biz_prospectus_draft_history
            WHERE project_id=? AND revision=?
            """, (rs, index) -> new DraftPreview(
                new DraftVersion(rs.getInt("revision"), rs.getObject("elapsed_ms", Long.class),
                    rs.getTimestamp("created_at").toLocalDateTime().toString()), chapterList(rs.getString("draft"))),
            id, revision).stream().findFirst().orElseThrow(() -> new ServiceException("历史稿件不存在"));
    }

    public byte[] exportClient(long id) throws IOException {
        Scope scope = scope();
        clientRequest(id, scope);
        List<Chapter> chapters = chapterList(project(id, scope, false).draft());
        return exportMaterialDraft(project(id, scope, false), chapters, null);
    }

    public byte[] export(long id, Integer version) throws IOException {
        ProjectRow row = project(id, scope(), false);
        if (version != null) {
            DraftPreview draft = historicalDraft(id, version);
            return exportDraft(id, row, draft.chapters(), draft.version().elapsedMs());
        }
        List<Chapter> chapters = chapterList(row.draft());
        if (chapters.isEmpty()) throw new ServiceException("请先生成整篇初稿");
        Long duration = history(id).stream().findFirst().map(DraftVersion::elapsedMs).orElse(null);
        return exportDraft(id, row, chapters, duration);
    }

    private byte[] exportDraft(long id, ProjectRow row, List<Chapter> chapters, Long duration) throws IOException {
        if (!chapters.isEmpty() && chapters.stream().allMatch(chapter -> ProspectusClientDraft.CHAPTERS.contains(chapter.id()))) {
            return exportMaterialDraft(row, chapters, duration);
        }
        if (chapters.stream().noneMatch(chapter -> ProspectusClientDraft.CHAPTERS.contains(chapter.id()))
            && chapters.stream().anyMatch(chapter -> ProspectusDocuments.scopedId(chapter.id()))) {
            return documents.exportTemplate(templateBytes(id), chapterList(row.outline()), chapters);
        }
        return documents.export(row.summary().name(), row.summary().period(), chapters, duration);
    }

    private byte[] exportMaterialDraft(ProjectRow row, List<Chapter> chapters, Long duration) throws IOException {
        boolean workingDraft = chapters.stream().anyMatch(chapter -> List.of(ProspectusClientDraft.FINANCE,
            ProspectusClientDraft.DEBT).contains(chapter.id()));
        return workingDraft ? documents.export(row.summary().name(), row.summary().period(), chapters, duration)
            : documents.exportClient(chapters);
    }

    static List<String> materialTargets(List<String> selected) {
        if (selected == null || selected.isEmpty()) return ProspectusClientDraft.CHAPTERS;
        Set<String> unique = new HashSet<>(selected);
        if (unique.size() != selected.size() || !ProspectusClientDraft.TARGETS.keySet().containsAll(unique)) {
            throw new ServiceException("请选择第二、五、六或七章");
        }
        return ProspectusClientDraft.CHAPTERS.stream()
            .filter(id -> unique.stream().anyMatch(number -> id.equals(ProspectusClientDraft.TARGETS.get(number)))).toList();
    }

    static List<Chapter> mergeMaterialDraft(List<Chapter> previous, Map<String, Chapter> completed) {
        List<Chapter> merged = new ArrayList<>();
        for (String id : ProspectusClientDraft.CHAPTERS) {
            Chapter value = completed.get(id);
            if (value == null) value = previous.stream().filter(chapter -> id.equals(chapter.id())).findFirst().orElse(null);
            if (value != null) merged.add(value);
        }
        previous.stream().filter(chapter -> !ProspectusClientDraft.CHAPTERS.contains(chapter.id())).forEach(merged::add);
        return merged;
    }

    public com.fasterxml.jackson.databind.JsonNode financialData(long id) {
        return JsonUtils.getObjectMapper().valueToTree(financialData(id, scope()));
    }

    private ProspectusFinancialData.Snapshot financialData(long id, Scope scope) {
        int revision = project(id, scope, false).materialRevision();
        var existing = jdbc.query("""
            SELECT payload FROM biz_prospectus_financial_data
            WHERE project_id=? AND source_revision=? AND schema_version=?
            """, (rs, index) -> rs.getString(1), id, revision, ProspectusFinancialData.VERSION);
        if (!existing.isEmpty()) return JsonUtils.parseObject(existing.get(0), ProspectusFinancialData.Snapshot.class);
        if (count(id, "kind='SOURCE' AND state='READY'") == 0 || count(id, "kind='SOURCE' AND state<>'READY'") != 0) {
            throw new ServiceException("请先上传本期材料并等候解析完成");
        }
        var snapshot = ProspectusFinancialData.extract(revision, sources(id));
        transaction.executeWithoutResult(status -> {
            if (project(id, scope, true).materialRevision() != revision) {
                throw new ServiceException("材料已更新，请刷新后重试");
            }
            jdbc.update("""
                INSERT INTO biz_prospectus_financial_data(project_id,source_revision,schema_version,payload)
                VALUES (?,?,?,?) AS new_data
                ON DUPLICATE KEY UPDATE source_revision=new_data.source_revision,
                    schema_version=new_data.schema_version,payload=new_data.payload
                """, id, revision, ProspectusFinancialData.VERSION, JsonUtils.toJsonString(snapshot));
        });
        return snapshot;
    }

    private void expire(long id, Scope scope) {
        jdbc.update("""
            UPDATE biz_prospectus_project SET job_state='FAILED',job_token=NULL,job_message='任务已中断，请查看是否可以继续生成'
            WHERE id=? AND tenant_id=? AND owner_id=? AND job_state='RUNNING'
              AND (job_heartbeat < NOW() - INTERVAL 18 MINUTE
                OR (job_checkpoint IS NOT NULL AND job_heartbeat < NOW() - INTERVAL 1 MINUTE))
            """, id, scope.tenant(), scope.owner());
    }

    private ProjectRow project(long id, Scope scope, boolean lock) {
        List<ProjectRow> results = jdbc.query("""
            SELECT *,draft IS NOT NULL AS has_draft FROM biz_prospectus_project
            WHERE id=? AND tenant_id=? AND owner_id=?
            """ + (lock ? " FOR UPDATE" : ""), (rs, index) -> {
                int revision = rs.getInt("revision");
                int sourceRevision = rs.getInt("source_revision");
                Checkpoint checkpoint = JsonUtils.parseObject(rs.getString("job_checkpoint"), Checkpoint.class);
                String state = rs.getString("job_state");
                boolean canResume = "FAILED".equals(state) && checkpoint != null
                    && checkpoint.revision() == revision && checkpoint.sourceRevision() == sourceRevision;
                return new ProjectRow(summary(rs), revision, sourceRevision, rs.getString("outline"), rs.getString("draft"),
                    new Job(state, rs.getInt("job_progress"), rs.getInt("job_total"),
                        rs.getString("job_message"), rs.getLong("job_tokens"), rs.getLong("job_elapsed_ms"), canResume),
                    rs.getString("job_token"), checkpoint);
            },
            id, scope.tenant(), scope.owner());
        if (results.isEmpty()) throw new ServiceException("项目不存在或无权访问");
        return results.get(0);
    }

    private Summary summary(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Summary(rs.getLong("id"), rs.getString("name"), rs.getString("period"), rs.getLong("model_id"),
            rs.getString("job_state"), rs.getBoolean("has_draft"), rs.getTimestamp("updated_at").toLocalDateTime().toString());
    }

    private Asset asset(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Asset(rs.getLong("id"), rs.getString("file_name"), rs.getString("kind"),
            rs.getString("state"), rs.getString("error_message"));
    }

    private MaterialRow material(long projectId, long id, boolean allowArchived) {
        List<MaterialRow> results = jdbc.query("SELECT id,oss_id,file_name,kind,state,error_message,passages FROM " + MATERIAL
            + " WHERE project_id=? AND id=?" + (allowArchived ? "" : " AND active=1"),
            (rs, index) -> new MaterialRow(asset(rs), rs.getLong("oss_id"), rs.getString("passages")), projectId, id);
        if (results.isEmpty()) throw new ServiceException("材料不存在或已移除");
        return results.get(0);
    }

    private int count(long projectId, String condition) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM " + MATERIAL +
            " WHERE project_id=? AND active=1 AND " + condition, Integer.class, projectId);
        return count == null ? 0 : count;
    }

    private long insert(String sql, Object... values) {
        GeneratedKeyHolder holder = new GeneratedKeyHolder();
        jdbc.update(conn -> {
            PreparedStatement statement = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < values.length; i++) statement.setObject(i + 1, values[i]);
            return statement;
        }, holder);
        return Objects.requireNonNull(holder.getKey()).longValue();
    }

    private void requireIdle(ProjectRow row) {
        if ("RUNNING".equals(row.job().state())) throw new ServiceException("正在撰写，完成后再操作");
    }

    private Scope scope() {
        Long owner = LoginHelper.getUserId();
        if (owner == null) throw new ServiceException("请先登录");
        String tenant = TenantHelper.getTenantId();
        return new Scope(tenant == null || tenant.isBlank() ? "000000" : tenant, owner);
    }

    private ChatModelVo availableModel(Long id) {
        ChatModelVo model = id == null ? null : models.queryById(id);
        if (model == null || !"Y".equals(model.getModelShow()) || !"chat".equals(model.getCategory())) {
            throw new ServiceException("请选择模型管理中可用的聊天模型");
        }
        return model;
    }

    private boolean isGateway(ChatModelVo model) {
        return "PYTHON_MODEL_GATEWAY".equals(model.getApiKey());
    }

    private boolean configured(ChatModelVo model, List<String> gatewayModels) {
        boolean fields = model.getApiKey() != null && !model.getApiKey().isBlank()
            && model.getApiHost() != null && !model.getApiHost().isBlank()
            && model.getProviderCode() != null && !model.getProviderCode().isBlank();
        if (!fields || !isGateway(model)) return fields;
        String name = model.getModelName().toLowerCase(Locale.ROOT);
        return gatewayModels.stream().anyMatch(available -> available.equals(name)
            || available.startsWith("qwen") && name.startsWith("qwen")
            || available.contains("deepseek") && name.contains("deepseek"));
    }

    private List<Chapter> chapterList(String raw) {
        return raw == null || raw.isBlank() ? List.of() : JsonUtils.parseObject(raw, CHAPTERS);
    }

    private String suffix(String name) {
        int position = name.lastIndexOf('.');
        return position == -1 ? "" : name.substring(position).toLowerCase(Locale.ROOT);
    }

    private String required(String value, int size, String message) {
        if (value == null || value.isBlank() || value.strip().length() > size) throw new ServiceException(message);
        return value.strip();
    }

    private String bounded(String value, int size) {
        return value == null ? "" : value.substring(0, Math.min(value.length(), size));
    }

    private long elapsed(long started) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }
}

