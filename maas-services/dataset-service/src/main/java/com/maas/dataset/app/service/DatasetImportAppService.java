/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.tenant.TenantContext;
import com.maas.dataset.app.dto.ImportTaskPageQuery;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.entity.DatasetImportTask;
import com.maas.dataset.domain.port.DatasetImportCommandPort;
import com.maas.dataset.domain.repository.DatasetImportTaskRepository;
import com.maas.dataset.domain.repository.DatasetRepository;
import com.maas.dataset.domain.vo.DatasetImportAssignment;
import com.maas.dataset.domain.vo.ImportEvent;
import com.maas.dataset.domain.vo.ImportStatus;
import com.maas.dataset.app.support.DatasetImportTransitionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 数据集导入应用服务（app 层）。
 *
 * <p>分层：app。编排「创建任务 → 选节点 → 下发」；无在线 dataset-importer 时保持 pending，
 * 待 NODE_REGISTER 后重派。</p>
 */
@Service
public class DatasetImportAppService {

    private static final Logger log = LoggerFactory.getLogger(DatasetImportAppService.class);

    private final DatasetRepository datasetRepository;
    private final DatasetImportTaskRepository taskRepository;
    private final DatasetImportTransitionService transitions;
    private final DatasetImportCommandPort commandPort;
    private final String bucket;
    private final String prefix;
    private final int defaultTimeoutSeconds;
    private final String defaultSecretRef;

    public DatasetImportAppService(DatasetRepository datasetRepository,
                                   DatasetImportTaskRepository taskRepository,
                                          DatasetImportTransitionService transitions,
                                   DatasetImportCommandPort commandPort,
                                   @Value("${maas.minio.bucket:maas-datasets}") String bucket,
                                   @Value("${maas.storage.dataset-prefix:datasets}") String prefix,
                                   @Value("${maas.import.default-timeout-seconds:86400}") int defaultTimeoutSeconds,
                                   @Value("${maas.import.default-secret-ref:hf-token}") String defaultSecretRef) {
        this.datasetRepository = datasetRepository;
        this.taskRepository = taskRepository;
        this.transitions = transitions;
        this.commandPort = commandPort;
        this.bucket = bucket;
        this.prefix = prefix;
        this.defaultTimeoutSeconds = defaultTimeoutSeconds;
        this.defaultSecretRef = defaultSecretRef;
    }

    /**
     * 触发导入：创建 pending 任务，有在线节点时下发。
     *
     * @param datasetId 数据集 ID
     * @param source    来源（M0 仅 hf）
     * @param repoId    HF 仓库 ID
     * @param revision  版本，可空
     * @param files     文件通配符，可空=全量
     * @return 新建任务
     */
    @Transactional
    public DatasetImportTask trigger(Long datasetId, String source, String repoId,
                                     String revision, List<String> files) {
        Dataset dataset = requireDataset(datasetId);
        // 以注册信息为准补默认值：来源/仓库 ID/版本
        String effectiveSource = (source == null || source.isBlank())
                ? normalizeSource(dataset.getOrigin())
                : source.trim().toLowerCase();
        String effectiveRepo = (repoId == null || repoId.isBlank()) ? dataset.getSourceRepoId() : repoId.trim();
        if ((effectiveRepo == null || effectiveRepo.isBlank())
                && dataset.getName() != null && dataset.getName().contains("/")) {
            // 历史数据：注册时未存 sourceRepoId，名称即仓库 ID（形如 org/name）
            effectiveRepo = dataset.getName().trim();
        }
        String effectiveRevision = (revision == null || revision.isBlank()) ? null : revision.trim();
        if (effectiveRepo == null || effectiveRepo.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "缺少仓库 ID（注册时未填写 sourceRepoId），请重新注册或手动指定");
        }
        if (!"hf".equals(effectiveSource) && !"modelscope".equals(effectiveSource)
                && !"http".equals(effectiveSource) && !"local".equals(effectiveSource)
                && !"sftp".equals(effectiveSource)) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "暂不支持该来源: " + effectiveSource
                            + "（当前支持 HuggingFace / ModelScope / HTTP / 本地路径 / SFTP）");
        }
        source = effectiveSource;
        repoId = effectiveRepo;
        revision = effectiveRevision;
        java.util.Optional<DatasetImportTask> active = taskRepository.findActiveByDatasetId(datasetId);
        if (active.isPresent()) {
            // 幂等：仅复用 source/repo/revision/files 完全一致的活动导入。
            DatasetImportTask running = active.get();
            boolean same = java.util.Objects.equals(normalize(running.getSource()), source)
                    && java.util.Objects.equals(normalize(running.getRepoId()), repoId)
                    && java.util.Objects.equals(normalize(running.getRevision()), revision)
                    && java.util.Objects.equals(normalize(running.getFilesJson()), encodeFiles(files));
            if (same) {
                return running;
            }
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "该数据集已有不同版本/文件参数的活动导入，请先取消或等待完成");
        }
        DatasetImportTask task = new DatasetImportTask();
        task.setDatasetId(datasetId);
        task.setSource(source.toLowerCase());
        task.setRepoId(repoId);
        task.setRevision(revision);
        task.setFilesJson(encodeFiles(files));
        task.setOutputUri(buildTargetUri(dataset));
        task.setStatus(ImportStatus.PENDING);
        task.setProgress(0);
        task.setDownloadedBytes(0L);
        task.setTotalBytes(0L);
        task.setCompletedFiles(0);
        task.setTotalFiles(0);
        DatasetImportTask saved = taskRepository.save(task);
        log.debug("[SERVICE] createImportTask taskId={} datasetId={} repoId={} targetUri={}",
                saved.getId(), datasetId, repoId, buildTargetUri(dataset));
        if (commandPort.isImporterOnline(TenantContext.getTenantId())) {
            assign(saved, dataset, files);
        }
        return saved;
    }

    /** 归一化幂等键字段。 */
    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** 任务详情。 */
    public DatasetImportTask taskDetail(Long taskId) {
        return taskRepository.findById(taskId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "导入任务不存在"));
    }

    /** 某数据集的导入任务分页。 */
    public PageResult<DatasetImportTask> pageByDataset(Long datasetId, ImportTaskPageQuery query) {
        return taskRepository.pageByDataset(datasetId, query.status(), query.page(), query.size());
    }

    /** 全量导入任务分页。 */
    public PageResult<DatasetImportTask> pageAll(ImportTaskPageQuery query) {
        return taskRepository.page(query.status(), query.page(), query.size());
    }

    /**
     * 取消导入任务。
     *
     * @param taskId 任务 ID
     * @param reason 原因
     * @return 更新后的任务
     */
    @Transactional
    public DatasetImportTask cancel(Long taskId, String reason) {
        DatasetImportTask task = taskDetail(taskId);
        if (task.isTerminal()) {
            throw new BizException(ErrorCode.TRAINING_JOB_TERMINAL, "任务已结束，无法取消");
        }
        transitions.transition(taskId, ImportEvent.CANCEL,
                java.util.Map.of("finished_at", java.time.OffsetDateTime.now()), "user",
                reason == null ? "user requested" : reason);
        commandPort.cancelTask(taskId.toString(),
                reason == null || reason.isBlank() ? "user requested" : reason);
        return task;
    }

    /** 节点上线后重派 pending 任务。 */
    @Transactional
    public void redispatchPending(long tenantId) {
        List<DatasetImportTask> pending = taskRepository.findByStatus(ImportStatus.PENDING);
        if (pending.isEmpty()) {
            return;
        }
        log.debug("[SERVICE] redispatchPending tenant={} count={}", tenantId, pending.size());
        for (DatasetImportTask task : pending) {
            datasetRepository.findById(task.getDatasetId()).ifPresent(d -> assign(task, d, null));
        }
    }

    /** 节点离线：running 置 failed。 */
    @Transactional
    public void failRunningTasks(String reason) {
        for (DatasetImportTask task : taskRepository.findByStatus(ImportStatus.RUNNING)) {
            task.markFailed(reason);
            taskRepository.update(task);
        }
    }

    /**
     * 暂停导入：非终态置 paused 并下发停止（保留断点与分片侧车，可恢复续传）。
     *
     * @param taskId 任务 ID
     * @return 更新后的任务
     */
    @Transactional
    public DatasetImportTask pause(Long taskId) {
        DatasetImportTask task = taskDetail(taskId);
        if (task.isTerminal()) {
            throw new BizException(ErrorCode.TRAINING_JOB_TERMINAL, "任务已结束，无法暂停");
        }
        if (task.getStatus() == ImportStatus.PAUSED) {
            return task;
        }
        transitions.transition(taskId, ImportEvent.PAUSE,
                java.util.Map.of(), "user", "paused by user");
        commandPort.cancelTask(taskId.toString(), "paused by user");
        log.info("[SERVICE] pauseImportTask taskId={}", taskId);
        return taskDetail(taskId);
    }

    /**
     * 恢复导入：paused → pending 并重新下发（断点续传）。
     *
     * @param taskId 任务 ID
     * @return 更新后的任务
     */
    @Transactional
    public DatasetImportTask resume(Long taskId) {
        DatasetImportTask task = taskDetail(taskId);
        if (task.getStatus() != ImportStatus.PAUSED) {
            throw new BizException(ErrorCode.DATASET_TASK_STATE, "仅暂停中的任务可恢复");
        }
        java.util.Map<String, Object> sets = new java.util.LinkedHashMap<>();
        sets.put("finished_at", null);
        sets.put("started_at", null);
        transitions.transition(taskId, ImportEvent.RESUME, sets, "user", "resumed by user");
        DatasetImportTask fresh = taskDetail(taskId);
        if (commandPort.isImporterOnline(TenantContext.getTenantId())) {
            datasetRepository.findById(fresh.getDatasetId()).ifPresent(d -> assign(fresh, d, null));
        }
        log.info("[SERVICE] resumeImportTask taskId={}", taskId);
        return fresh;
    }

    /**
     * 自动重试一次失败任务（FAILED → PENDING，清空错误并计数 +1，有节点则重新下发）。
     *
     * @param taskId 任务 ID
     */
    @Transactional
    public DatasetImportTask retryFailed(Long taskId) {
        DatasetImportTask task = taskDetail(taskId);
        if (task.getStatus() != ImportStatus.FAILED) {
            return task;
        }
        // 已存在其它活动任务（pending/running）时不再重试本任务，避免触发
        // uq_dataset_import_active 唯一约束冲突（手动重导入与自动重试竞争）。
        java.util.Optional<DatasetImportTask> active = taskRepository.findActiveByDatasetId(task.getDatasetId());
        if (active.isPresent() && !active.get().getId().equals(taskId)) {
            log.warn("[SERVICE] skip auto retry taskId={} superseded by active task {}",
                    taskId, active.get().getId());
            abandonFailed(taskId, "superseded by active import task " + active.get().getId());
            return taskDetail(taskId);
        }
        int next = (task.getRetryCount() == null ? 0 : task.getRetryCount()) + 1;
        java.util.Map<String, Object> sets = new java.util.LinkedHashMap<>();
        sets.put("finished_at", null);
        sets.put("started_at", null);
        sets.put("error_message", null);
        sets.put("retry_count", next);
        try {
            transitions.transition(taskId, ImportEvent.RETRY, sets, "system", "auto_retry");
        } catch (org.springframework.dao.DuplicateKeyException ex) {
            // 并发下仍可能撞 uq_dataset_import_active（手动重导入抢先）；放弃本次重试
            log.warn("[SERVICE] auto retry conflict taskId={} err={}", taskId, ex.getMessage());
            abandonFailed(taskId, "superseded by active import task");
            return taskDetail(taskId);
        }
        DatasetImportTask fresh = taskRepository.findById(taskId).orElse(task);
        if (commandPort.isImporterOnline(TenantContext.getTenantId())) {
            datasetRepository.findById(fresh.getDatasetId()).ifPresent(d -> assign(fresh, d, null));
        }
        log.info("[SERVICE] autoRetryImportTask taskId={} datasetId={} attempt={}",
                taskId, fresh.getDatasetId(), next);
        return fresh;
    }

    /**
     * 重试耗尽：FAILED → ABANDONED（终态）。
     *
     * @param taskId 任务 ID
     * @param reason 原因
     */
    @Transactional
    public void abandonFailed(Long taskId, String reason) {
        DatasetImportTask task = taskDetail(taskId);
        if (task.getStatus() != ImportStatus.FAILED) {
            return;
        }
        transitions.transition(taskId, ImportEvent.RETRY_EXHAUSTED,
                java.util.Map.of("finished_at", java.time.OffsetDateTime.now(),
                        "error_message", reason == null ? "auto retry exhausted" : reason),
                "system", "auto_retry_exhausted");
        log.warn("[SERVICE] abandonImportTask taskId={} reason={}", taskId, reason);
    }

    /** 组装并下发。 */
    private void assign(DatasetImportTask task, Dataset dataset, List<String> files) {
        // 未显式传过滤条件时复用任务持久化的通配符（恢复/重派/自动重试场景）
        List<String> effectiveFiles = (files != null && !files.isEmpty())
                ? files : decodeFiles(task.getFilesJson());
        DatasetImportAssignment assignment = new DatasetImportAssignment(
                task.getId().toString(), task.getSource(), task.getRepoId(), task.getRevision(),
                effectiveFiles, buildTargetUri(dataset), defaultSecretRef, defaultTimeoutSeconds);
        commandPort.assignImportTask(assignment);
        log.debug("[SERVICE] dispatchImportTask taskId={} repoId={} files={}",
                task.getId(), task.getRepoId(), effectiveFiles);
    }

    /** 文件通配符 → 持久化串（换行分隔；空=全量）。 */
    private static String encodeFiles(List<String> files) {
        return (files == null || files.isEmpty()) ? null : String.join("\n", files);
    }

    /** 持久化串 → 文件通配符（空=全量）。 */
    private static List<String> decodeFiles(String filesJson) {
        return (filesJson == null || filesJson.isBlank()) ? null : List.of(filesJson.split("\n"));
    }

    /** 目标前缀：s3://{bucket}/{prefix}/tenant-{t}/{datasetId}/v{version}/。 */
    private String buildTargetUri(Dataset dataset) {
        int version = dataset.getVersion() == null ? 1 : dataset.getVersion();
        // 语义化路径：datasets/tenant-<tid>/<repoSlug>/v<version>/
        return "s3://" + bucket + "/" + prefix
                + "/tenant-" + TenantContext.getTenantId() + "/"
                + com.maas.dataset.app.support.DatasetPaths.slug(dataset)
                + "/v" + version + "/";
    }

    /** 来源归一化：huggingface→hf，modelscope→modelscope，其余小写。 */
    private static String normalizeSource(String raw) {
        if (raw == null || raw.isBlank()) {
            return "hf";
        }
        String s = raw.trim().toLowerCase();
        return switch (s) {
            case "huggingface", "hf", "hugging_face" -> "hf";
            case "modelscope", "ms" -> "modelscope";
            case "http", "https", "url", "web" -> "http";
            case "local", "host", "path", "file", "filesystem" -> "local";
            case "sftp", "ssh" -> "sftp";
            default -> s;
        };
    }

    private Dataset requireDataset(Long id) {
        return datasetRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.DATASET_NOT_FOUND, "数据集不存在"));
    }
}
