/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.minio.MinioTemplate;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.tenant.TenantContext;
import com.maas.serving.adapter.web.dto.ImageGenQueueStatusResponse;
import com.maas.serving.app.dto.ImageGenTaskCreateCmd;
import com.maas.serving.domain.entity.ImageGenTask;
import com.maas.serving.domain.entity.ImageGenTaskSnapshot;
import com.maas.serving.domain.port.ImageGenWorkerCatalog;
import com.maas.serving.domain.repository.ImageGenTaskRepository;
import com.maas.serving.domain.repository.ImageGenTaskSnapshotRepository;
import com.maas.serving.domain.vo.ImageGenStatus;
import com.maas.serving.domain.vo.ImageGenTaskScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * 图像生成任务状态机与 PostgreSQL 队列（ADR-0018）。
 *
 * <p>分层：app/service。状态唯一事实源为 imagegen_task；worker 不直接访问数据库。</p>
 */
@Service
public class ImageGenTaskService {

    private static final Logger log = LoggerFactory.getLogger(ImageGenTaskService.class);

    private final ImageGenTaskRepository repository;
    private final int maxQueueLen;
    private final int leaseSeconds;
    private final int maxAttempts;
    private final int maxWaitSeconds;
    private final int maxRecovery;
    private final int recoveryPriority;
    private final ImageGenAssetResolver assetResolver;
    private final ImageGenWorkerCatalog workerCatalog;
    /** 终态治理结算；测试/兼容构造下为 null。 */
    private ImageGenTaskSettlementService settlementService;
    /** 过程快照仓储；测试/兼容构造下为 null。 */
    private ImageGenTaskSnapshotRepository snapshotRepository;
    /** MinIO 客户端；测试/兼容构造下为 null。 */
    private MinioTemplate minio;
    /** 来源/来源对照图服务；测试/兼容构造下为 null。 */
    private ImageGenSourceService sourceService;
    /** 生成条件图服务；测试/兼容构造下为 null。 */
    private ImageGenConditionService conditionService;

    /** 测试/兼容构造：无资产解析器和 worker 目录预检。 */
    public ImageGenTaskService(ImageGenTaskRepository repository,
                            @Value("${maas.imagegen.queue.max-len:50}") int maxQueueLen,
                            @Value("${maas.imagegen.queue.lease-seconds:60}") int leaseSeconds,
                            @Value("${maas.imagegen.queue.max-attempts:2}") int maxAttempts,
                            @Value("${maas.imagegen.queue.max-wait-seconds:0}") int maxWaitSeconds) {
        this(repository, maxQueueLen, leaseSeconds, maxAttempts, maxWaitSeconds, 3, 100, null, null);
    }

    /** 测试/兼容构造：无 worker 目录预检。 */
    public ImageGenTaskService(ImageGenTaskRepository repository,
                            @Value("${maas.imagegen.queue.max-len:50}") int maxQueueLen,
                            @Value("${maas.imagegen.queue.lease-seconds:60}") int leaseSeconds,
                            @Value("${maas.imagegen.queue.max-attempts:2}") int maxAttempts,
                            @Value("${maas.imagegen.queue.max-wait-seconds:0}") int maxWaitSeconds,
                            ImageGenAssetResolver assetResolver) {
        this(repository, maxQueueLen, leaseSeconds, maxAttempts, maxWaitSeconds, 3, 100,
                assetResolver, null);
    }

    /** 测试/兼容构造：沿用默认恢复上限与恢复优先级。 */
    public ImageGenTaskService(ImageGenTaskRepository repository,
                            int maxQueueLen, int leaseSeconds, int maxAttempts,
                            int maxWaitSeconds, ImageGenAssetResolver assetResolver,
                            ImageGenWorkerCatalog workerCatalog) {
        this(repository, maxQueueLen, leaseSeconds, maxAttempts, maxWaitSeconds, 3, 100,
                assetResolver, workerCatalog);
    }

    @Autowired
    public ImageGenTaskService(ImageGenTaskRepository repository,
                            @Value("${maas.imagegen.queue.max-len:50}") int maxQueueLen,
                            @Value("${maas.imagegen.queue.lease-seconds:60}") int leaseSeconds,
                            @Value("${maas.imagegen.queue.max-attempts:2}") int maxAttempts,
                            @Value("${maas.imagegen.queue.max-wait-seconds:0}") int maxWaitSeconds,
                            @Value("${maas.imagegen.recovery.max-count:3}") int maxRecovery,
                            @Value("${maas.imagegen.recovery.priority:100}") int recoveryPriority,
                            ImageGenAssetResolver assetResolver,
                            ImageGenWorkerCatalog workerCatalog) {
        this.repository = repository;
        this.maxQueueLen = Math.max(1, maxQueueLen);
        this.leaseSeconds = Math.max(5, leaseSeconds);
        this.maxAttempts = Math.max(1, maxAttempts);
        this.maxWaitSeconds = Math.max(0, maxWaitSeconds);
        this.maxRecovery = Math.max(0, maxRecovery);
        this.recoveryPriority = Math.max(0, recoveryPriority);
        this.assetResolver = assetResolver;
        this.workerCatalog = workerCatalog;
    }

    /** 注入终态结算（保持旧测试构造兼容）。 */
    @Autowired(required = false)
    public void setSettlementService(ImageGenTaskSettlementService settlementService) {
        this.settlementService = settlementService;
    }

    /** 注入过程快照仓储（保持旧测试构造兼容）。 */
    @Autowired(required = false)
    public void setSnapshotRepository(ImageGenTaskSnapshotRepository snapshotRepository) {
        this.snapshotRepository = snapshotRepository;
    }

    /** 注入 MinIO（任务删除清理对象）。 */
    @Autowired(required = false)
    public void setMinio(MinioTemplate minio) {
        this.minio = minio;
    }

    /** 注入来源/来源对照图服务（保持旧测试构造兼容）。 */
    @Autowired(required = false)
    public void setSourceService(ImageGenSourceService sourceService) {
        this.sourceService = sourceService;
    }

    /** 注入生成条件图服务（保持旧测试构造兼容）。 */
    @Autowired(required = false)
    public void setConditionService(ImageGenConditionService conditionService) {
        this.conditionService = conditionService;
    }

    /**
     * 创建普通任务；相同租户 + 幂等键返回已有任务。
     *
     * @param cmd 创建命令
     * @return 任务
     */
    @Transactional
    public ImageGenTask create(ImageGenTaskCreateCmd cmd) {
        return create(cmd, false);
    }

    /**
     * 创建任务；相同租户 + 幂等键返回已有任务。
     *
     * @param cmd            创建命令
     * @param needsCondition 是否需要生成参考图能力
     * @return 任务
     */
    @Transactional
    public ImageGenTask create(ImageGenTaskCreateCmd cmd, boolean needsCondition) {
        long tenantId = TenantContext.getTenantId();
        String key = normalizeIdempotencyKey(cmd.idempotencyKey());
        Optional<ImageGenTask> existing = repository.findByIdempotencyKey(tenantId, key);
        if (existing.isPresent()) {
            return existing.get();
        }
        if (repository.countByStatus(ImageGenStatus.QUEUED) >= maxQueueLen) {
            throw new BizException(ErrorCode.IMAGEGEN_QUEUE_FULL,
                    "图像生成任务队列已满（上限 " + maxQueueLen + "）");
        }
        String baseModelUri = cmd.baseModelUri();
        String baseDigest = cmd.baseDigest();
        String resolvedQuantizedUri = null;
        String resolvedQuantizedDigest = null;
        if (cmd.variantId() != null) {
            if (assetResolver == null) {
                throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE, "平台资产解析器不可用");
            }
            ImageGenAssetResolver.ResolvedAsset asset =
                    assetResolver.resolveBase(cmd.baseModelId(), cmd.variantId());
            baseModelUri = asset.uri();
            baseDigest = asset.digest();
            if (asset.quantized()) {
                resolvedQuantizedUri = asset.quantizedTransformerUri();
                resolvedQuantizedDigest = asset.quantizedTransformerDigest();
            }
        }
        requireS3Uri(baseModelUri, "baseModelUri");
        if (baseDigest == null || baseDigest.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "baseDigest 不能为空");
        }
        String adapterUri = cmd.adapterUri();
        String adapterDigest = cmd.adapterDigest();
        if (cmd.adapterArtifactId() != null) {
            if (assetResolver == null) {
                throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE, "平台资产解析器不可用");
            }
            ImageGenAssetResolver.ResolvedAsset asset =
                    assetResolver.resolveAdapter(cmd.adapterArtifactId(), cmd.baseModelId());
            adapterUri = asset.uri();
            adapterDigest = asset.digest();
        }
        boolean hasAdapterUri = adapterUri != null && !adapterUri.isBlank();
        boolean hasAdapterDigest = adapterDigest != null && !adapterDigest.isBlank();
        if (hasAdapterUri != hasAdapterDigest) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "adapterUri 与 adapterDigest 必须同时提供");
        }
        if (hasAdapterUri) {
            requireS3Uri(adapterUri, "adapterUri");
        } else if (resolvedQuantizedUri != null) {
            adapterUri = resolvedQuantizedUri;
            adapterDigest = resolvedQuantizedDigest;
            hasAdapterUri = true;
            hasAdapterDigest = true;
            requireS3Uri(adapterUri, "adapterUri");
        }
        ImageGenTask task = ImageGenTask.create(
                tenantId, key, cmd.modelId().trim(), blankToNull(baseModelUri),
                baseDigest.trim(), blankToNull(adapterUri),
                blankToNull(adapterDigest), cmd.prompt().trim(),
                blankToNull(cmd.negativePrompt()), valueOrDefault(cmd.width(), 1024),
                valueOrDefault(cmd.height(), 1024), valueOrDefault(cmd.steps(), 30),
                cmd.cfg() == null ? 7.0 : cmd.cfg(), cmd.seed(),
                normalizeScheduler(cmd.scheduler()),
                valueOrDefault(cmd.priority(), 0), maxAttempts);
        task.setBaseModelId(cmd.baseModelId());
        task.setVariantId(cmd.variantId());
        task.setAdapterArtifactId(cmd.adapterArtifactId());
        task.setCreatedBy(cmd.createdBy());
        task.setCreatedByName(cmd.createdByName());
        task.setSnapshotEnabled(Boolean.TRUE.equals(cmd.snapshotEnabled()));
        task.setSnapshotIntervalSteps(cmd.snapshotIntervalSteps());
        task.setSnapshotMaxCount(cmd.snapshotMaxCount() == null ? 12 : cmd.snapshotMaxCount());
        validateDimensions(task.getWidth(), task.getHeight());
        preflightWorker(task, needsCondition);
        ImageGenTask saved;
        try {
            saved = repository.save(task);
        } catch (DuplicateKeyException ex) {
            return repository.findByIdempotencyKey(tenantId, key)
                    .orElseThrow(() -> new BizException(ErrorCode.DATA_CONFLICT, "幂等键冲突"));
        }
        if (sourceService != null && cmd.sourceUrl() != null && !cmd.sourceUrl().isBlank()) {
            sourceService.attach(saved.getId(), tenantId, cmd.sourceUrl(),
                    !Boolean.FALSE.equals(cmd.sourceAutoFetch()));
        }
        return saved;
    }

    /**
     * 创建带单图 subject 条件参考图的任务；任务与条件图同一事务。
     *
     * @param cmd            创建命令
     * @param referenceBytes 条件图片字节
     * @return 任务
     */
    @Transactional
    public ImageGenTask createWithReference(ImageGenTaskCreateCmd cmd, byte[] referenceBytes) {
        if (conditionService == null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "生成参考图服务不可用");
        }
        conditionService.assertSupported(cmd.modelId());
        ImageGenTask task = create(cmd, true);
        if (conditionService.find(task.getId()).isEmpty()) {
            conditionService.store(task.getId(), task.getTenantId(), referenceBytes);
        }
        return task;
    }

    /** 查询任务（租户内）。 */
    public ImageGenTask get(Long id) {
        return repository.findById(id)
                .filter(task -> task.getTenantId() != null
                        && task.getTenantId().equals(TenantContext.getTenantId()))
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "图像生成任务不存在"));
    }

    /**
     * worker 注册时对账：某个旧进程遗留的 running/leased 任务不在新进程的
     * runningTasks 中，直接置失败，避免旧任务与重启后的新任务同时显示。
     *
     * @param workerId      worker 节点 ID
     * @param runningTaskIds 新进程上报的在途任务
     * @return 被清理的旧任务数
     */
    @Transactional
    public int reconcileWorkerOnRegister(String workerId, String workerBootId,
                                         List<String> runningTaskIds) {
        Set<String> running = new HashSet<>(runningTaskIds == null ? List.of() : runningTaskIds);
        int recovered = 0;
        for (ImageGenTask task : repository.findActiveByWorker(workerId)) {
            if (running.contains(String.valueOf(task.getId()))) {
                continue;
            }
            if (task.getCancelRequestedAt() != null) {
                task.confirmCancel();
                repository.update(task);
                continue;
            }
            if (task.getRecoveryCount() >= maxRecovery) {
                task.fail("WORKER_RESTARTED_EXHAUSTED",
                        "worker 重启后自动恢复次数已用尽");
                repository.update(task);
                if (settlementService != null) {
                    settlementService.settle(task, "imagegen.fail");
                }
                log.warn("[IMAGEGEN RECONCILE] recovery exhausted taskId={} workerId={}",
                        task.getId(), workerId);
                continue;
            }
            if (repository.requeueAfterWorkerRestart(task.getId(), workerId, recoveryPriority)) {
                recovered++;
                log.warn("[IMAGEGEN RECONCILE] requeued after worker restart taskId={} "
                                + "workerId={} bootId={}", task.getId(), workerId, workerBootId);
            }
        }
        if (recovered > 0) {
            log.warn("[IMAGEGEN RECONCILE] recovered={} workerId={}", recovered, workerId);
        }
        return recovered;
    }

    /** 租户内分页查询任务；scope 控制活跃/最近 7 天/全部历史。 */
    public PageResult<ImageGenTask> page(String status, String scope, long page, long size) {
        ImageGenStatus filter = null;
        if (status != null && !status.isBlank()) {
            try {
                filter = ImageGenStatus.fromWire(status.trim());
            } catch (IllegalArgumentException ex) {
                throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
            }
        }
        ImageGenTaskScope taskScope;
        try {
            taskScope = ImageGenTaskScope.fromWire(scope);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        }
        return repository.page(filter, taskScope, page, size);
    }

    /** 删除失败/取消任务及其快照对象；成功/运行中任务禁止删除。 */
    @Transactional
    public void delete(Long id) {
        ImageGenTask task = get(id);
        if (task.getStatus() != ImageGenStatus.FAILED
                && task.getStatus() != ImageGenStatus.CANCELLED) {
            throw new BizException(ErrorCode.INVALID_PARAM, "仅失败或已取消任务可删除");
        }
        List<ImageGenTaskSnapshot> snapshots = snapshotRepository == null
                ? List.of() : snapshotRepository.findByTaskId(id);
        removeObject(task.getOutputBucket(), task.getOutputKey());
        for (ImageGenTaskSnapshot snapshot : snapshots) {
            removeObject(snapshot.getBucket(), snapshot.getObjectKey());
        }
        if (snapshotRepository != null) {
            snapshotRepository.deleteByTaskId(id);
        }
        if (sourceService != null) {
            sourceService.deleteForTask(id);
        }
        if (conditionService != null) {
            conditionService.deleteForTask(id);
        }
        repository.deleteById(id);
        log.info("[IMAGEGEN DELETE] taskId={} snapshots={}", id, snapshots.size());
    }

    /** 删除对象；对象不存在/存储异常不阻断任务删除。 */
    private void removeObject(String bucket, String key) {
        if (minio == null || bucket == null || bucket.isBlank()
                || key == null || key.isBlank()) {
            return;
        }
        try {
            minio.remove(bucket, key);
        } catch (Exception ex) {  // noqa: BLE001 - 清理失败只记录，避免任务无法删除
            log.warn("[IMAGEGEN DELETE] remove object failed bucket={} key={}: {}",
                    bucket, key, ex.getMessage());
        }
    }

    /** 软隐藏终态任务；保留输出和审计，仅从默认列表移除。 */
    @Transactional
    public ImageGenTask hide(Long id) {
        ImageGenTask task = get(id);
        if (!task.isTerminal()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "仅终态任务可隐藏");
        }
        task.setHiddenAt(OffsetDateTime.now());
        var context = com.maas.common.web.security.UserContext.get();
        task.setHiddenBy(context == null ? null : context.getUserId());
        repository.update(task);
        log.info("[IMAGEGEN HIDE] taskId={}", id);
        return task;
    }

    /** 恢复隐藏任务。 */
    @Transactional
    public ImageGenTask unhide(Long id) {
        ImageGenTask task = get(id);
        task.setHiddenAt(null);
        task.setHiddenBy(null);
        repository.update(task);
        log.info("[IMAGEGEN UNHIDE] taskId={}", id);
        return task;
    }

    /** 设置收藏/优质结果标记。 */
    @Transactional
    public ImageGenTask setFavorite(Long id, boolean favorite) {
        ImageGenTask task = get(id);
        task.setFavorite(favorite);
        repository.update(task);
        log.info("[IMAGEGEN FAVORITE] taskId={} favorite={}", id, favorite);
        return task;
    }

    /** 失败任务重试：复制完整参数创建新任务，保留原任务。 */
    @Transactional
    public ImageGenTask retry(Long id) {
        ImageGenTask source = get(id);
        if (source.getStatus() != ImageGenStatus.FAILED) {
            throw new BizException(ErrorCode.INVALID_PARAM, "仅失败任务可重试");
        }
        var context = com.maas.common.web.security.UserContext.get();
        ImageGenTaskCreateCmd cmd = new ImageGenTaskCreateCmd(
                "retry-" + UUID.randomUUID(), source.getModelId(),
                source.getBaseModelId(), source.getVariantId(), source.getAdapterArtifactId(),
                source.getBaseModelUri(), source.getBaseDigest(), source.getAdapterUri(),
                source.getAdapterDigest(), source.getPrompt(), source.getNegativePrompt(),
                source.getWidth(), source.getHeight(), source.getSteps(), source.getCfg(),
                source.getSeed(), source.getScheduler(), source.getPriority(),
                source.isSnapshotEnabled(), source.getSnapshotIntervalSteps(),
                source.getSnapshotMaxCount(), null, false,
                context == null ? source.getCreatedBy() : context.getUserId(),
                context == null ? source.getCreatedByName() : context.getUsername());
        boolean needsCondition = conditionService != null
                && conditionService.find(source.getId()).isPresent();
        ImageGenTask created = create(cmd, needsCondition);
        if (sourceService != null) {
            sourceService.copy(source.getId(), created.getId(), created.getTenantId());
        }
        if (needsCondition && !conditionService.copy(
                source.getId(), created.getId(), created.getTenantId())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "生成参考图复制失败");
        }
        created.setRetryOfTaskId(source.getId());
        repository.update(created);
        log.info("[IMAGEGEN RETRY] source={} new={}", id, created.getId());
        return created;
    }

    /** 取消任务；终态幂等返回。 */
    @Transactional
    public ImageGenTask cancel(Long id) {
        ImageGenTask task = get(id);
        if (task.isTerminal()) {
            return task;
        }
        // LEASED 可能已被 worker 领取并开始执行；先下发取消，等待 worker 确认。
        if (task.getStatus() == ImageGenStatus.QUEUED
                || (task.getStatus() == ImageGenStatus.LEASED
                    && (task.getWorkerId() == null || task.getWorkerId().isBlank()))) {
            task.cancelNow();
        } else {
            task.requestCancel();
        }
        repository.update(task);
        log.info("[IMAGEGEN TASK CANCEL] taskId={} status={}", id,
                task.getStatus() == null ? null : task.getStatus().wire());
        return task;
    }

    /** 队列状态。 */
    public ImageGenQueueStatusResponse queueStatus() {
        long queued = repository.countByStatus(ImageGenStatus.QUEUED);
        long oldest = repository.oldestQueuedAt(TenantContext.getTenantId())
                .map(start -> Math.max(0, OffsetDateTime.now().toEpochSecond()
                        - start.toEpochSecond()))
                .orElse(0L);
        return new ImageGenQueueStatusResponse(
                queued,
                repository.countByStatus(ImageGenStatus.LEASED),
                repository.countByStatus(ImageGenStatus.LOADING),
                repository.countByStatus(ImageGenStatus.RUNNING),
                repository.countByStatus(ImageGenStatus.POSTPROCESSING),
                oldest, maxQueueLen, 0, 0, 0, 0);
    }

    /** 调度器：跨租户读取 queued 任务（只读快照）。 */
    public List<ImageGenTask> queuedTasks(int limit) {
        return repository.findQueued(Math.max(1, limit));
    }

    /** 调度器：条件领取指定任务（不依赖 TenantContext）。 */
    public Optional<ImageGenTask> leaseTask(Long id, String workerId) {
        return leaseTask(id, workerId, null);
    }

    /** 领取任务并写入 worker bootId + 本次租约令牌。 */
    public Optional<ImageGenTask> leaseTask(Long id, String workerId, String workerBootId) {
        if (id == null || workerId == null || workerId.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "任务/workerId 不能为空");
        }
        return repository.leaseTask(id, workerId.trim(), workerBootId,
                UUID.randomUUID().toString(), leaseSeconds);
    }

    /** 领取后下发失败：退回 queued。 */
    public void requeueLease(Long id, String workerId) {
        repository.requeueLease(id, workerId);
    }

    /** 参数缺失等 queued 任务直接失败。 */
    public void failQueued(Long id, String code, String message) {
        repository.failQueued(id, code, message);
        log.warn("[IMAGEGEN TASK] queued failed taskId={} code={}", id, code);
    }

    /** 原子领取任务。 */
    public Optional<ImageGenTask> leaseNext(String workerId) {
        if (workerId == null || workerId.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "workerId 不能为空");
        }
        return repository.leaseNext(TenantContext.getTenantId(), workerId.trim(), leaseSeconds);
    }

    /** 续租。 */
    public void heartbeat(Long id, String workerId) {
        OffsetDateTime now = OffsetDateTime.now();
        boolean renewed = repository.renewLease(id, workerId,
                now.plusSeconds(leaseSeconds), now);
        if (!renewed) {
            throw new BizException(ErrorCode.IMAGEGEN_TASK_LEASE_INVALID, "任务租约已失效");
        }
    }

    /** worker 确认开始加载。 */
    @Transactional
    public ImageGenTask markLoading(Long id, String workerId) {
        return markLoading(id, workerId, null);
    }

    public ImageGenTask markLoading(Long id, String workerId, String leaseToken) {
        ImageGenTask task = requireWorker(id, workerId, leaseToken);
        task.markLoading(OffsetDateTime.now().plusSeconds(leaseSeconds));
        repository.update(task);
        return task;
    }

    /** worker 开始推理。 */
    @Transactional
    public ImageGenTask markRunning(Long id, String workerId) {
        return markRunning(id, workerId, null);
    }

    public ImageGenTask markRunning(Long id, String workerId, String leaseToken) {
        ImageGenTask task = requireWorker(id, workerId, leaseToken);
        task.markRunning(OffsetDateTime.now().plusSeconds(leaseSeconds));
        repository.update(task);
        return task;
    }

    /** worker 进入后处理。 */
    @Transactional
    public ImageGenTask markPostprocessing(Long id, String workerId) {
        return markPostprocessing(id, workerId, null);
    }

    public ImageGenTask markPostprocessing(Long id, String workerId, String leaseToken) {
        ImageGenTask task = requireWorker(id, workerId, leaseToken);
        task.markPostprocessing(OffsetDateTime.now().plusSeconds(leaseSeconds));
        repository.update(task);
        return task;
    }

    /** worker 成功；允许结果省略 postprocessing 进度时补齐状态。 */
    @Transactional
    public ImageGenTask markSucceeded(Long id, String workerId, String outputBucket,
                                   String outputKey) {
        return markSucceeded(id, workerId, outputBucket, outputKey, null);
    }

    public ImageGenTask markSucceeded(Long id, String workerId, String outputBucket,
                                   String outputKey, String leaseToken) {
        ImageGenTask cancelled = requireWorker(id, workerId, leaseToken);
        if (cancelled.getCancelRequestedAt() != null) {
            cancelled.confirmCancel();
            repository.update(cancelled);
            return cancelled;
        }
        ImageGenTask task = requireWorker(id, workerId, leaseToken);
        if (task.getStatus() == ImageGenStatus.SUCCEEDED) {
            return task;
        }
        if (task.getStatus() == ImageGenStatus.LOADING) {
            task.markRunning(OffsetDateTime.now().plusSeconds(leaseSeconds));
        }
        if (task.getStatus() == ImageGenStatus.RUNNING) {
            task.markPostprocessing(OffsetDateTime.now().plusSeconds(leaseSeconds));
        }
        task.succeed(outputBucket, outputKey);
        repository.update(task);
        return task;
    }

    /** 处理 worker 阶段进度；只做合法状态迁移，重复/乱序进度忽略。 */
    @Transactional
    public void applyProgress(Long id, String workerId, String phase, int progress,
                              Integer step, Integer totalSteps, Integer etaSeconds) {
        applyProgress(id, workerId, phase, progress, step, totalSteps, etaSeconds, null);
    }

    public void applyProgress(Long id, String workerId, String phase, int progress,
                              Integer step, Integer totalSteps, Integer etaSeconds,
                              String leaseToken) {
        ImageGenTask task = requireWorker(id, workerId, leaseToken);
        ImageGenStatus status = task.getStatus();
        if ("loading".equals(phase) && status == ImageGenStatus.LEASED) {
            task.markLoading(OffsetDateTime.now().plusSeconds(leaseSeconds));
        } else if ("running".equals(phase) && status == ImageGenStatus.LOADING) {
            task.markRunning(OffsetDateTime.now().plusSeconds(leaseSeconds));
        } else if ("postprocessing".equals(phase) && status == ImageGenStatus.RUNNING) {
            task.markPostprocessing(OffsetDateTime.now().plusSeconds(leaseSeconds));
        }
        status = task.getStatus();
        boolean matches = ("loading".equals(phase) && status == ImageGenStatus.LOADING)
                || ("running".equals(phase) && status == ImageGenStatus.RUNNING)
                || ("postprocessing".equals(phase) && status == ImageGenStatus.POSTPROCESSING);
        if (!matches) {
            return;
        }
        task.updateProgress(phase, progress, step, totalSteps, etaSeconds);
        repository.updateProgress(task);
    }

    /** 记录过程快照；重复上报幂等。 */
    @Transactional
    public ImageGenTask recordSnapshot(Long id, String workerId, int step, int totalSteps,
                                       String bucket, String objectKey, String checksum,
                                       Long sizeBytes) {
        if (snapshotRepository == null) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "快照仓储不可用");
        }
        ImageGenTask task = requireWorker(id, workerId);
        ImageGenTaskSnapshot snapshot = ImageGenTaskSnapshot.create(
                task.getTenantId(), task.getId(), step, totalSteps, bucket, objectKey,
                checksum, sizeBytes);
        ImageGenTaskSnapshot saved = snapshotRepository.saveIfAbsent(snapshot);
        boolean newer = task.getLatestSnapshotStep() == null
                || step >= task.getLatestSnapshotStep();
        if (newer && (task.getLatestSnapshotId() == null
                || !task.getLatestSnapshotId().equals(saved.getId()))) {
            task.recordSnapshot(saved.getId(), step, objectKey);
            repository.updateSnapshot(task);
        }
        return task;
    }

    /** worker 确认取消。 */
    @Transactional
    public ImageGenTask confirmCancel(Long id, String workerId) {
        return confirmCancel(id, workerId, null);
    }

    @Transactional
    public ImageGenTask confirmCancel(Long id, String workerId, String leaseToken) {
        ImageGenTask task = requireWorker(id, workerId, leaseToken);
        if (task.isTerminal()) {
            return task;
        }
        task.confirmCancel();
        repository.update(task);
        return task;
    }

    /** worker 失败。 */
    @Transactional
    public ImageGenTask markFailed(Long id, String workerId, String errorCode,
                                String errorMessage) {
        return markFailed(id, workerId, errorCode, errorMessage, null);
    }

    @Transactional
    public ImageGenTask markFailed(Long id, String workerId, String errorCode,
                                String errorMessage, String leaseToken) {
        ImageGenTask task = requireWorker(id, workerId, leaseToken);
        task.fail(errorCode, errorMessage);
        repository.update(task);
        return task;
    }

    /** 回收过期租约；条件更新避免与心跳互相覆盖。 */
    @Transactional
    public int reapExpired(int limit) {
        OffsetDateTime now = OffsetDateTime.now();
        int reaped = 0;
        if (maxWaitSeconds > 0) {
            for (ImageGenTask task : repository.findTimedOutQueued(
                    now.minusSeconds(maxWaitSeconds), limit)) {
                if (repository.failQueueTimeout(task.getId())) {
                    reaped++;
                    settleReaped(task.getId());
                }
            }
        }
        for (ImageGenTask task : repository.findExpiredLeases(now, limit)) {
            boolean terminal = task.getAttempts() >= task.getMaxAttempts();
            boolean changed = terminal
                    ? repository.failExpired(task.getId(), now, "LEASE_EXPIRED",
                            "worker 租约超时")
                    : repository.requeueExpired(task.getId(), now);
            if (changed) {
                reaped++;
                if (terminal) {
                    settleReaped(task.getId());
                }
            }
        }
        if (reaped > 0) {
            log.warn("[IMAGEGEN TASK REAPER] reaped={}", reaped);
        }
        return reaped;
    }

    /** reaper 终态补审计/GPU 结算。 */
    private void settleReaped(Long id) {
        if (settlementService == null) {
            return;
        }
        repository.findById(id).ifPresent(task -> settlementService.settle(task, "imagegen.fail"));
    }

    private ImageGenTask requireWorker(Long id, String workerId) {
        return requireWorker(id, workerId, null);
    }

    private ImageGenTask requireWorker(Long id, String workerId, String leaseToken) {
        ImageGenTask task = get(id);
        if (workerId == null || !workerId.equals(task.getWorkerId())) {
            throw new BizException(ErrorCode.IMAGEGEN_TASK_LEASE_INVALID, "worker 租约不匹配");
        }
        if (task.getLeaseToken() != null && leaseToken != null
                && !task.getLeaseToken().equals(leaseToken)) {
            throw new BizException(ErrorCode.IMAGEGEN_TASK_LEASE_INVALID, "worker 租约令牌不匹配");
        }
        return task;
    }

    private static String normalizeIdempotencyKey(String value) {
        String key = blankToNull(value);
        if (key == null) {
            return "auto-" + UUID.randomUUID();
        }
        if (key.length() > 128) {
            throw new BizException(ErrorCode.INVALID_PARAM, "Idempotency-Key 过长");
        }
        return key;
    }

    /** 任务是否保存了生成参考图。 */
    public boolean hasCondition(Long taskId) {
        return conditionService != null && taskId != null
                && conditionService.find(taskId).isPresent();
    }

    /** 在线 worker 已存在但均不支持任务参数时快速失败，避免无意义排队。 */
    private void preflightWorker(ImageGenTask task, boolean needsCondition) {
        if (workerCatalog == null || !workerCatalog.hasOnlineWorkers(task.getTenantId())) {
            return;
        }
        boolean needsLora = task.getAdapterDigest() != null;
        if (workerCatalog.hasCompatibleWorker(task.getTenantId(), task.getWidth(),
                task.getHeight(), needsLora, task.getScheduler(), needsCondition)) {
            return;
        }
        int maxResolution = workerCatalog.list(task.getTenantId()).stream()
                .mapToInt(ImageGenWorkerCatalog.Slot::maxResolution)
                .max().orElse(0);
        throw new BizException(ErrorCode.IMAGEGEN_NO_CAPABLE_WORKER,
                "当前在线 imagegen-worker 不支持该任务参数：尺寸 "
                        + task.getWidth() + "x" + task.getHeight()
                        + "，最大边长 " + maxResolution
                        + "，LoRA=" + needsLora
                        + "，条件图=" + needsCondition
                        + "，采样器=" + task.getScheduler());
    }

    private static void validateDimensions(int width, int height) {
        if (width < 512 || height < 512 || width > 2048 || height > 2048
                || width % 8 != 0 || height % 8 != 0) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "分辨率需在 512–2048 且为 8 的倍数");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** 校验平台受控 s3 地址（拒绝相对路径穿越）。 */
    private static void requireS3Uri(String value, String field) {
        String uri = blankToNull(value);
        if (uri == null || !uri.startsWith("s3://") || uri.contains("..")) {
            throw new BizException(ErrorCode.INVALID_PARAM, field + " 必须是受控的 s3:// 地址");
        }
    }

    /** 采样器别名归一化到 imagegen-worker 能力清单。 */
    private static String normalizeScheduler(String value) {
        String raw = blankOrDefault(value, "dpmpp-2m-karras").trim();
        return switch (raw.toLowerCase().replace(" ", "").replace("_", "")) {
            case "dpm++2m", "dpm++2mkarras", "dpmpp2mkarras" -> "dpmpp-2m-karras";
            case "euler" -> "euler";
            case "eulera", "euler-a", "eulerancestral" -> "euler-a";
            case "ddim" -> "ddim";
            default -> raw;
        };
    }

    private static String blankOrDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static int valueOrDefault(Integer value, int fallback) {
        return value == null ? fallback : value;
    }
}
