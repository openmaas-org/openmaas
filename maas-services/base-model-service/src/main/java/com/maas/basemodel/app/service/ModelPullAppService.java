/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.basemodel.app.dto.ModelPullCmd;
import com.maas.basemodel.app.dto.PullTaskPageQuery;
import com.maas.basemodel.domain.entity.BaseModel;
import com.maas.basemodel.domain.entity.ModelPullTask;
import com.maas.basemodel.domain.port.RuntimeCommandPort;
import com.maas.basemodel.domain.repository.BaseModelRepository;
import com.maas.basemodel.domain.repository.ModelPullTaskRepository;
import com.maas.basemodel.app.support.ModelPullTransitionService;
import com.maas.basemodel.domain.vo.PullSource;
import com.maas.basemodel.domain.vo.PullEvent;
import com.maas.basemodel.domain.vo.PullStatus;
import com.maas.basemodel.domain.vo.PullTaskAssignment;
import com.maas.basemodel.domain.vo.PullTaskQuery;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.dao.DataIntegrityViolationException;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 基模拉取应用服务（app 层）。
 *
 * <p>分层：app。编排“创建任务 → 选节点 → 下发”；无在线 puller 时任务保持 pending，
 * 待节点 NODE_REGISTER 后由 WS handler 重派。</p>
 */
@Service
public class ModelPullAppService {

    private static final Logger log = LoggerFactory.getLogger(ModelPullAppService.class);

    private final BaseModelRepository baseModelRepository;
    private final ModelPullTaskRepository pullTaskRepository;
    private final ModelPullTransitionService transitions;
    private final RuntimeCommandPort runtimeCommandPort;
    private final ObjectMapper objectMapper;
    private final int defaultTimeoutSeconds;
    private final String defaultSecretRef;
    private final String modelBucket;
    private final String modelPrefix;

    public ModelPullAppService(BaseModelRepository baseModelRepository,
                               ModelPullTaskRepository pullTaskRepository,
                               ModelPullTransitionService transitions,
                               RuntimeCommandPort runtimeCommandPort,
                               ObjectMapper objectMapper,
                               @Value("${maas.pull.default-timeout-seconds:86400}") int defaultTimeoutSeconds,
                               @Value("${maas.pull.default-secret-ref:hf-token}") String defaultSecretRef,
                               @Value("${maas.storage.model-bucket:maas-models}") String modelBucket,
                               @Value("${maas.storage.model-prefix:base-models}") String modelPrefix) {
        this.baseModelRepository = baseModelRepository;
        this.pullTaskRepository = pullTaskRepository;
        this.transitions = transitions;
        this.runtimeCommandPort = runtimeCommandPort;
        this.objectMapper = objectMapper;
        this.defaultTimeoutSeconds = defaultTimeoutSeconds;
        this.defaultSecretRef = defaultSecretRef;
        this.modelBucket = modelBucket;
        this.modelPrefix = modelPrefix;
    }

    /**
     * 触发拉取：创建 pending 任务并在有在线 puller 时下发。
     *
     * @param baseModelId 基模 ID
     * @param cmd         触发命令（可空字段回落基模注册值）
     * @return 新建任务
     * @throws BizException 40400 基模不存在；40902 已有进行中任务；41000 不允许拉取
     */
    @Transactional
    public ModelPullTask trigger(Long baseModelId, ModelPullCmd cmd) {
        BaseModel model = baseModelRepository.findById(baseModelId)
                .orElseThrow(() -> new BizException(ErrorCode.BASE_MODEL_NOT_FOUND, "基模不存在"));
        if (!model.isPullable()) {
            throw new BizException(ErrorCode.BASE_MODEL_NOT_PULLABLE, "已废弃基模不可拉取");
        }
        String source = firstNonBlank(cmd.source(), model.getSource(), "hf");
        try {
            PullSource.fromWire(source);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "不支持的来源: " + source);
        }
        String repoId = firstNonBlank(cmd.repoId(), model.getSourceRepoId());
        if (repoId == null || !repoId.matches("[\\w.-]+/[\\w.-]+")) {
            throw new BizException(ErrorCode.INVALID_PARAM, "仓库 ID 需形如 Org/Model");
        }
        // MP1 单模型单活动任务：命中进行中任务则直接复用返回（幂等）
        var active = pullTaskRepository.findActiveByBaseModelId(baseModelId);
        if (active.isPresent()) {
            log.debug("[SERVICE] reuse active pull task baseModelId={} taskId={}", baseModelId, active.get().getId());
            return active.get();
        }
        String revision = firstNonBlank(cmd.revision(), model.getSourceRevision(), "main");
        log.debug("[SERVICE] createPullTask baseModelId={} source={} repoId={} revision={}",
                baseModelId, source, repoId, revision);
        if (cmd.pullerNodeId() != null && !cmd.pullerNodeId().isBlank()
                && !runtimeCommandPort.isPullerOnline(TenantContext.getTenantId(), cmd.pullerNodeId())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "指定拉取器离线: " + cmd.pullerNodeId());
        }
        ModelPullTask task = buildTask(model, source, repoId, revision, cmd);
        ModelPullTask saved;
        try {
            saved = pullTaskRepository.save(task);
        } catch (DataIntegrityViolationException ex) {
            return pullTaskRepository.findActiveByBaseModelId(baseModelId)
                    .orElseThrow(() -> new BizException(ErrorCode.PULL_TASK_ACTIVE));
        }
        log.debug("[SERVICE] createPullTask saved taskId={} status={} targetUri={}",
                saved.getId(), saved.getStatus(), buildTargetUri(repoId, revision));
        dispatchIfPullerOnline(saved, model, cmd, repoId);
        return saved;
    }

    /**
     * 查询任务详情。
     *
     * @param taskId 任务 ID
     * @return 任务
     * @throws BizException 不存在返回 40400
     */
    public ModelPullTask taskDetail(Long taskId) {
        return pullTaskRepository.findById(taskId)
                .orElseThrow(() -> new BizException(ErrorCode.PULL_TASK_NOT_FOUND, "拉取任务不存在"));
    }

    /**
     * 分页查询某基模的拉取历史。
     *
     * @param baseModelId 基模 ID
     * @param query       查询条件
     * @return 分页结果
     */
    public PageResult<ModelPullTask> pageByModel(Long baseModelId, PullTaskPageQuery query) {
        PullTaskQuery domainQuery = new PullTaskQuery(query.status(), null, null);
        return pullTaskRepository.pageByBaseModelId(baseModelId, domainQuery, query.page(), query.size());
    }

    /**
     * 分页查询全部拉取任务（全局面板/任务列表）。
     *
     * @param query 查询条件
     * @return 分页结果
     */
    public PageResult<ModelPullTask> pageAll(PullTaskPageQuery query) {
        PullTaskQuery domainQuery = new PullTaskQuery(query.status(), query.keyword(), query.source());
        return pullTaskRepository.page(domainQuery, query.page(), query.size());
    }

    /**
     * 批量查询基模名称（供列表展示）。
     *
     * @param ids 基模 ID 集合
     * @return id → name（不存在则忽略）
     */
    public Map<Long, String> modelNames(Collection<Long> ids) {
        Map<Long, String> names = new HashMap<>();
        for (Long id : ids) {
            if (id == null || names.containsKey(id)) {
                continue;
            }
            baseModelRepository.findById(id).ifPresent(m -> names.put(id, m.getName()));
        }
        return names;
    }

    /**
     * 取消拉取任务。
     *
     * @param taskId 任务 ID
     * @param reason 取消原因
     * @return 更新后的任务
     * @throws BizException 40400 不存在；40903 已结束
     */
    @Transactional
    public ModelPullTask cancel(Long taskId, String reason) {
        ModelPullTask task = taskDetail(taskId);
        if (task.isTerminal()) {
            throw new BizException(ErrorCode.PULL_TASK_NOT_CANCELLABLE);
        }
        // Java 侧为状态唯一事实来源：立即置 cancelled 释放并发防重索引；
        // 若 puller 在途，同时下发取消指令，其迟到结果由后续 handler 按终态忽略。
        ModelPullTask updated = transitions.transition(taskId, PullEvent.CANCEL,
                java.util.Map.of("finished_at", java.time.OffsetDateTime.now()),
                "user", reason == null || reason.isBlank() ? "user requested" : reason);
        log.debug("[SERVICE] cancelPullTask taskId={} reason={}", taskId, reason);
        runtimeCommandPort.cancelTask(taskId.toString(),
                reason == null || reason.isBlank() ? "user requested" : reason);
        return updated;
    }

    /**
     * 节点上线后重派当前租户所有 pending 任务。
     *
     * <p>调用方（NODE_REGISTER handler）需已设置 TenantContext，租户拦截器据此过滤。</p>
     *
     * @param tenantId 租户 ID（仅用于日志与一致性校验）
     */
    @Transactional
    public void redispatchPending(long tenantId) {
        List<ModelPullTask> pending = pullTaskRepository.findByStatus(PullStatus.PENDING);
        if (pending.isEmpty()) {
            return;
        }
        log.debug("[SERVICE] redispatchPending tenant={} count={}", tenantId, pending.size());
        for (ModelPullTask task : pending) {
            baseModelRepository.findById(task.getBaseModelId()).ifPresent(model -> {
                PullTaskAssignment assignment = new PullTaskAssignment(
                        task.getId().toString(), model.getId(), task.getSource(), task.getRepoId(),
                        task.getRevision(), task.getMirrorEndpoint(),
                        buildTargetUri(task.getRepoId(), task.getRevision()),
                        parseFiles(task.getFilesJson()), parseFiles(task.getExcludePatterns()),
                        defaultSecretRef, defaultTimeoutSeconds, null);
                runtimeCommandPort.assignPullTask(assignment);
            });
        }
    }

    /**
     * 节点离线时把在途 running 任务置为 failed，允许重新拉取。
     *
     * @param reason 失败原因
     */
    @Transactional
    public void failRunningTasks(String reason) {
        for (ModelPullTask task : pullTaskRepository.findByStatus(PullStatus.RUNNING)) {
            transitions.transition(task.getId(), PullEvent.FAIL,
                    java.util.Map.of("error_message", reason,
                            "finished_at", java.time.OffsetDateTime.now()),
                    "system", reason);
            log.debug("[SERVICE] failRunningTask taskId={} reason={}", task.getId(), reason);
        }
    }

    /**
     * 运行时重启对账：快照中不存在的 RUNNING 拉取任务视为丢失（先失败再立即重派）。
     *
     * @param runningTaskIds 该 puller 上报的在途任务 ID 快照（null 视为全部丢失）
     * @param reason         原因
     * @return 处理的任务数
     */
    @Transactional
    public int reconcileLost(java.util.List<String> runningTaskIds, String reason) {
        java.util.Set<String> alive = runningTaskIds == null ? java.util.Set.of()
                : new java.util.HashSet<>(runningTaskIds);
        int count = 0;
        for (ModelPullTask task : pullTaskRepository.findByStatus(PullStatus.RUNNING)) {
            if (alive.contains(String.valueOf(task.getId()))) {
                continue;
            }
            transitions.transition(task.getId(), PullEvent.FAIL,
                    java.util.Map.of("error_message", reason + " (retriable)",
                            "finished_at", java.time.OffsetDateTime.now()),
                    "system", reason);
            retryFailed(task.getId());   // 立即重派（staging 续传），不等自动重试调度
            count++;
        }
        if (count > 0) {
            log.warn("[SERVICE] reconcileLostPulls count={} reason={}", count, reason);
        }
        return count;
    }

    /** 有在线 puller 时下发 TASK_ASSIGN；否则保持 pending 等待重派。 */
    /**
     * 删除拉取任务（进行中则先取消），逻辑删除。
     *
     * @param taskId 任务 ID
     */
    @Transactional
    public void delete(Long taskId) {
        ModelPullTask task = taskDetail(taskId);
        if (!task.isTerminal()) {
            transitions.transition(taskId, PullEvent.CANCEL,
                    java.util.Map.of("finished_at", java.time.OffsetDateTime.now()),
                    "user", "deleted by user");
            runtimeCommandPort.cancelTask(taskId.toString(), "deleted by user");
        }
        pullTaskRepository.logicDeleteByIds(java.util.List.of(taskId));
        log.info("[SERVICE] deletePullTask taskId={}", taskId);
    }

    /**
     * 暂停拉取：置 paused 并下发取消（停止传输，保留 staging 续传）。
     *
     * @param taskId 任务 ID
     * @return 更新后的任务
     */
    @Transactional
    public ModelPullTask pause(Long taskId) {
        try {
            ModelPullTask updated = transitions.transition(taskId, PullEvent.PAUSE,
                    java.util.Map.of(), "user", "paused by user");
            runtimeCommandPort.cancelTask(taskId.toString(), "paused by user");
            log.info("[SERVICE] pausePullTask taskId={}", taskId);
            return updated;
        } catch (IllegalStateException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        }
    }

    /**
     * 恢复拉取：paused → pending 并重新下发（staging 续传）。
     *
     * @param taskId 任务 ID
     * @return 更新后的任务
     */
    @Transactional
    public ModelPullTask resume(Long taskId) {
        java.util.Map<String, Object> resumeSets = new java.util.LinkedHashMap<>();
        resumeSets.put("finished_at", null);
        resumeSets.put("started_at", null);
        resumeSets.put("error_message", null);
        ModelPullTask task;
        try {
            task = transitions.transition(taskId, PullEvent.RESUME, resumeSets, "user", "resumed by user");
        } catch (IllegalStateException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        }
        BaseModel model = baseModelRepository.findById(task.getBaseModelId()).orElse(null);
        if (model != null) {
            dispatchIfPullerOnline(task, model, new ModelPullCmd(
                    null, null, null, null, null, null, null, null, null), task.getRepoId());
        }
        log.info("[SERVICE] resumePullTask taskId={}", taskId);
        return task;
    }

    /**
     * 重试失败/取消的任务（复用同任务，保留 staging 续传）。
     *
     * @param taskId 任务 ID
     * @return 复用后的任务
     */
    @Transactional
    public ModelPullTask retry(Long taskId) {
        ModelPullTask task = taskDetail(taskId);
        // 兼容历史脏数据：同模型若存在其它活动任务，先使其终止，保证「单模型单活动任务」。
        // 后台不产生 CANCELLED（取消仅用户可发起）→ 置 FAILED 后立即 ABANDONED（终态、不再自动重试）。
        pullTaskRepository.findActiveByBaseModelId(task.getBaseModelId()).ifPresent(active -> {
            if (!active.getId().equals(taskId) && !active.isTerminal()) {
                transitions.transition(active.getId(), PullEvent.FAIL,
                        java.util.Map.of("error_message", "superseded by retry",
                                "finished_at", java.time.OffsetDateTime.now()), "system", "superseded");
                transitions.transition(active.getId(), PullEvent.RETRY_EXHAUSTED,
                        java.util.Map.of("error_message", "superseded by retry"), "system", "superseded");
                log.warn("[SERVICE] supersede active task {} on retry of {}", active.getId(), taskId);
            }
        });
        java.util.Map<String, Object> retrySets = new java.util.LinkedHashMap<>();
        retrySets.put("finished_at", null);
        retrySets.put("started_at", null);
        retrySets.put("error_message", null);
        retrySets.put("retry_count", (task.getRetryCount() == null ? 0 : task.getRetryCount()) + 1);
        ModelPullTask saved;
        try {
            saved = transitions.transition(taskId, PullEvent.RETRY, retrySets, "user", "retry");
        } catch (IllegalStateException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        }
        BaseModel model = baseModelRepository.findById(saved.getBaseModelId()).orElse(null);
        if (model != null) {
            ModelPullCmd cmd = new ModelPullCmd(null, null, null, null, null, null, null, null, null);
            dispatchIfPullerOnline(saved, model, cmd, saved.getRepoId());
        }
        return saved;
    }

    /**
     * 自动重试一次失败任务（FAILED → PENDING，重试计数 +1，有 puller 则重新下发）。
     *
     * @param taskId 任务 ID
     */
    @Transactional
    public void retryFailed(Long taskId) {
        ModelPullTask task = taskDetail(taskId);
        if (task.getStatus() != PullStatus.FAILED) {
            return;
        }
        // 自动重试让位于已有活动任务：避免 FAILED→PENDING 撞同基模单活动任务唯一索引。
        var active = pullTaskRepository.findActiveByBaseModelId(task.getBaseModelId());
        if (active.isPresent() && !active.get().getId().equals(taskId) && !active.get().isTerminal()) {
            log.warn("[SERVICE] skip auto retry taskId={} baseModelId={} activeTaskId={}",
                    taskId, task.getBaseModelId(), active.get().getId());
            transitions.transition(taskId, PullEvent.RETRY_EXHAUSTED,
                    java.util.Map.of("finished_at", java.time.OffsetDateTime.now(),
                            "error_message", "superseded by active pull task " + active.get().getId()),
                    "system", "auto_retry_superseded");
            return;
        }
        java.util.Map<String, Object> sets = new java.util.LinkedHashMap<>();
        sets.put("finished_at", null);
        sets.put("started_at", null);
        sets.put("error_message", null);
        sets.put("retry_count", (task.getRetryCount() == null ? 0 : task.getRetryCount()) + 1);
        ModelPullTask saved = transitions.transition(taskId, PullEvent.RETRY, sets, "system", "auto_retry");
        BaseModel model = baseModelRepository.findById(saved.getBaseModelId()).orElse(null);
        if (model != null) {
            dispatchIfPullerOnline(saved, model, new ModelPullCmd(
                    null, null, null, null, null, null, null, null, null), saved.getRepoId());
        }
        log.info("[SERVICE] autoRetryPullTask taskId={} baseModelId={}", taskId, saved.getBaseModelId());
    }

    /**
     * 重试耗尽：FAILED → ABANDONED（终态）。
     *
     * @param taskId 任务 ID
     * @param reason 原因
     */
    @Transactional
    public void abandonFailed(Long taskId, String reason) {
        ModelPullTask task = taskDetail(taskId);
        if (task.getStatus() != PullStatus.FAILED) {
            return;
        }
        transitions.transition(taskId, PullEvent.RETRY_EXHAUSTED,
                java.util.Map.of("finished_at", java.time.OffsetDateTime.now(),
                        "error_message", reason == null ? "auto retry exhausted" : reason),
                "system", "auto_retry_exhausted");
        log.warn("[SERVICE] abandonPullTask taskId={} reason={}", taskId, reason);
    }

    private void dispatchIfPullerOnline(ModelPullTask task, BaseModel model,
                                        ModelPullCmd cmd, String repoId) {
        long tenantId = TenantContext.getTenantId();
        if (!runtimeCommandPort.isPullerOnline(tenantId, cmd.pullerNodeId())) {
            log.debug("[SERVICE] puller offline, task {} stays pending (tenant={})", task.getId(), tenantId);
            return;
        }
        PullTaskAssignment assignment = new PullTaskAssignment(
                task.getId().toString(),
                model.getId(),
                task.getSource(),
                repoId,
                task.getRevision(),
                task.getMirrorEndpoint(),
                buildTargetUri(task.getRepoId(), task.getRevision()),
                cmd.files(),
                cmd.excludePatterns(),
                firstNonBlank(cmd.secretRef(), defaultSecretRef),
                cmd.timeoutSeconds() == null ? defaultTimeoutSeconds : cmd.timeoutSeconds(),
                cmd.pullerNodeId());
        log.debug("[SERVICE] dispatchPullTask taskId={} repoId={} targetUri={} files={}",
                task.getId(), repoId, assignment.targetUri(), cmd.files());
        runtimeCommandPort.assignPullTask(assignment);
    }

    /** 构造领域任务（pending）。 */
    private ModelPullTask buildTask(BaseModel model, String source, String repoId,
                                    String revision, ModelPullCmd cmd) {
        ModelPullTask task = new ModelPullTask();
        task.setBaseModelId(model.getId());
        task.setSource(source);
        task.setRepoId(repoId);
        task.setRevision(revision);
        task.setMirrorEndpoint(firstNonBlank(cmd.endpoint(), model.getMirrorEndpoint()));
        task.setStatus(PullStatus.PENDING);
        task.setProgress(0);
        task.setDownloadedBytes(0L);
        task.setCompletedFiles(0);
        task.setFilesJson(writeFilesJson(cmd.files()));
        task.setExcludePatterns(writeFilesJson(cmd.excludePatterns()));
        return task;
    }

    /** MinIO 目标前缀：s3://{bucket}/{prefix}/tenant-{tenantId}/{baseModelId}/{revision}/。 */
    private String buildTargetUri(String repoId, String revision) {
        long tenantId = TenantContext.getTenantId();
        String repo = (repoId == null || repoId.isBlank()) ? "unknown" : repoId;
        String rev = (revision == null || revision.isBlank()) ? "main" : revision;
        // 语义化路径：base-models/tenant-<tid>/<org>/<name>/<revision>/
        return "s3://" + modelBucket + "/" + modelPrefix
                + "/tenant-" + tenantId + "/" + repo + "/" + rev + "/";
    }

    /** 序列化文件过滤规则；失败不影响主流程，返回 null。 */
    private String writeFilesJson(List<String> files) {
        if (files == null || files.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(files);
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    /** 反序列化文件过滤规则；失败返回 null（表示全部文件）。 */
    private List<String> parseFiles(String filesJson) {
        if (filesJson == null || filesJson.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(filesJson, new TypeReference<List<String>>() {
            });
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    /** 返回第一个非空白值；全空返回 null。 */
    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }
}
