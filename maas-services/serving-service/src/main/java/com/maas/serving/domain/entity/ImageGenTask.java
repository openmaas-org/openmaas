/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.entity;

import com.maas.serving.domain.vo.ImageGenStatus;

import java.time.OffsetDateTime;

/**
 * 文生图任务聚合根（ADR-0018）。
 *
 * <p>分层：domain。状态迁移集中在此，禁止外部直接改 status。</p>
 */
public class ImageGenTask {

    private Long id;
    private Long tenantId;
    private String idempotencyKey;
    private ImageGenStatus status;
    private int priority;
    private String modelId;
    private Long baseModelId;
    private Long variantId;
    private Long adapterArtifactId;
    private String baseModelUri;
    private String baseDigest;
    private String adapterUri;
    private String adapterDigest;
    private String prompt;
    private String negativePrompt;
    private int width;
    private int height;
    private int steps;
    private double cfg;
    private Long seed;
    private String scheduler;
    /** 创建者用户 ID（体验审计/额度归属）。 */
    private String createdBy;
    /** 创建者登录名。 */
    private String createdByName;
    private int attempts;
    private int maxAttempts;
    private OffsetDateTime leaseUntil;
    private String workerId;
    /** worker 进程启动标识；用于拒绝旧进程结果。 */
    private String workerBootId;
    /** 本次领取的租约令牌；worker 结果/进度回传。 */
    private String leaseToken;
    /** worker 重启自动恢复次数。 */
    private int recoveryCount;
    /** 恢复任务调度优先级；不影响业务 priority。 */
    private int recoveryPriority;
    private String errorCode;
    private String errorMessage;
    private String outputBucket;
    private String outputKey;
    /** 当前阶段进度百分比。 */
    private int progress;
    /** 当前阶段：loading/running/postprocessing。 */
    private String phase;
    /** 当前采样步。 */
    private Integer currentStep;
    /** 总采样步数。 */
    private Integer totalSteps;
    /** 预计剩余秒数。 */
    private Integer etaSeconds;
    /** 是否开启过程快照。 */
    private boolean snapshotEnabled;
    /** 快照间隔步数；空=自动。 */
    private Integer snapshotIntervalSteps;
    /** 快照数量上限；默认 12。 */
    private int snapshotMaxCount = 12;
    /** 已生成快照数。 */
    private int snapshotCount;
    /** 最新快照 ID。 */
    private Long latestSnapshotId;
    /** 最新快照步数。 */
    private Integer latestSnapshotStep;
    /** 最新快照对象 key。 */
    private String latestSnapshotKey;
    private OffsetDateTime cancelRequestedAt;
    /** 软隐藏时间；非空任务默认不出现在列表。 */
    private OffsetDateTime hiddenAt;
    /** 隐藏操作人。 */
    private String hiddenBy;
    /** 收藏/优质结果标记。 */
    private boolean favorite;
    /** 重试来源任务 ID。 */
    private Long retryOfTaskId;
    private OffsetDateTime createdAt;
    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;
    private OffsetDateTime updatedAt;

    /** 创建 queued 任务。 */
    public static ImageGenTask create(Long tenantId, String idempotencyKey, String modelId,
                                   String baseDigest, String adapterDigest, String prompt,
                                   String negativePrompt, int width, int height, int steps,
                                   double cfg, Long seed, String scheduler, int priority,
                                   int maxAttempts) {
        return create(tenantId, idempotencyKey, modelId, null, baseDigest, null,
                adapterDigest, prompt, negativePrompt, width, height, steps, cfg, seed,
                scheduler, priority, maxAttempts);
    }

    /** 创建任务（含平台受控的 s3 资产地址）。 */
    public static ImageGenTask create(Long tenantId, String idempotencyKey, String modelId,
                                   String baseModelUri, String baseDigest, String adapterUri,
                                   String adapterDigest, String prompt, String negativePrompt,
                                   int width, int height, int steps, double cfg, Long seed,
                                   String scheduler, int priority, int maxAttempts) {
        ImageGenTask task = new ImageGenTask();
        task.tenantId = tenantId;
        task.idempotencyKey = idempotencyKey;
        task.status = ImageGenStatus.QUEUED;
        task.modelId = modelId;
        task.baseModelUri = baseModelUri;
        task.baseDigest = baseDigest;
        task.adapterUri = adapterUri;
        task.adapterDigest = adapterDigest;
        task.prompt = prompt;
        task.negativePrompt = negativePrompt;
        task.width = width;
        task.height = height;
        task.steps = steps;
        task.cfg = cfg;
        task.seed = seed;
        task.scheduler = scheduler;
        task.priority = Math.max(0, priority);
        task.maxAttempts = Math.max(1, maxAttempts);
        task.createdAt = OffsetDateTime.now();
        task.updatedAt = task.createdAt;
        return task;
    }

    /** 是否终态。 */
    public boolean isTerminal() {
        return status != null && status.terminal();
    }

    /** 是否允许取消。 */
    public boolean canCancel() {
        return status != null && !isTerminal();
    }

    /** 领取任务（queued → leased）。 */
    public void lease(String workerId, OffsetDateTime leaseUntil) {
        lease(workerId, leaseUntil, null, null);
    }

    /** 领取任务，并记录 worker bootId 与租约令牌。 */
    public void lease(String workerId, OffsetDateTime leaseUntil, String workerBootId,
                      String leaseToken) {
        require(status == ImageGenStatus.QUEUED, "任务不是 queued");
        this.status = ImageGenStatus.LEASED;
        this.workerId = workerId;
        this.leaseUntil = leaseUntil;
        this.workerBootId = workerBootId;
        this.leaseToken = leaseToken;
        this.recoveryPriority = 0;
        this.attempts++;
        if (startedAt == null) {
            startedAt = OffsetDateTime.now();
        }
        touch();
    }

    /** worker 重启后自动恢复：保留任务 ID/创建时间，回到 queued 并提升恢复优先级。 */
    public void recoverAfterWorkerRestart(int recoveryPriority) {
        require(status != null && status.leased(), "任务没有活跃租约");
        this.status = ImageGenStatus.QUEUED;
        this.recoveryCount++;
        this.recoveryPriority = Math.max(0, recoveryPriority);
        this.progress = 0;
        this.phase = null;
        this.currentStep = null;
        this.totalSteps = null;
        this.etaSeconds = null;
        clearLease();
        touch();
    }

    /** worker 已加载模型（leased → loading）。 */
    public void markLoading(OffsetDateTime leaseUntil) {
        require(status == ImageGenStatus.LEASED, "任务不是 leased");
        status = ImageGenStatus.LOADING;
        this.leaseUntil = leaseUntil;
        touch();
    }

    /** 开始推理（loading → running）。 */
    public void markRunning(OffsetDateTime leaseUntil) {
        require(status == ImageGenStatus.LOADING, "任务不是 loading");
        status = ImageGenStatus.RUNNING;
        this.leaseUntil = leaseUntil;
        touch();
    }

    /** 进入后处理（running → postprocessing）。 */
    public void markPostprocessing(OffsetDateTime leaseUntil) {
        require(status == ImageGenStatus.RUNNING, "任务不是 running");
        status = ImageGenStatus.POSTPROCESSING;
        this.leaseUntil = leaseUntil;
        touch();
    }

    /** 更新阶段内进度与当前采样步。 */
    public void updateProgress(String phase, int progress, Integer step, Integer totalSteps,
                               Integer etaSeconds) {
        this.phase = phase;
        this.progress = Math.max(0, Math.min(100, progress));
        this.currentStep = step;
        this.totalSteps = totalSteps;
        this.etaSeconds = etaSeconds;
        touch();
    }

    /** 记录最新过程快照。 */
    public void recordSnapshot(Long snapshotId, int step, String objectKey) {
        this.snapshotCount++;
        this.latestSnapshotId = snapshotId;
        this.latestSnapshotStep = step;
        this.latestSnapshotKey = objectKey;
        touch();
    }

    /** 成功（postprocessing → succeeded）。 */
    public void succeed(String outputBucket, String outputKey) {
        require(status == ImageGenStatus.POSTPROCESSING, "任务不是 postprocessing");
        status = ImageGenStatus.SUCCEEDED;
        this.outputBucket = outputBucket;
        this.outputKey = outputKey;
        this.progress = 100;
        this.phase = "postprocessing";
        this.etaSeconds = 0;
        clearLease();
        finishedAt = OffsetDateTime.now();
        touch();
    }

    /** 失败（任意非终态 → failed）。 */
    public void fail(String errorCode, String errorMessage) {
        require(status != null && !isTerminal(), "任务已结束");
        status = ImageGenStatus.FAILED;
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
        clearLease();
        finishedAt = OffsetDateTime.now();
        touch();
    }

    /** 直接取消 queued/leased 任务。 */
    public void cancelNow() {
        require(status == ImageGenStatus.QUEUED || status == ImageGenStatus.LEASED,
                "只有 queued/leased 可直接取消");
        status = ImageGenStatus.CANCELLED;
        cancelRequestedAt = OffsetDateTime.now();
        clearLease();
        finishedAt = cancelRequestedAt;
        touch();
    }

    /** 请求取消运行中任务；worker 确认后进入 cancelled。 */
    public void requestCancel() {
        require(status != null && !isTerminal(), "任务已结束");
        cancelRequestedAt = OffsetDateTime.now();
        touch();
    }

    /** 取消确认（worker 停止后调用）。 */
    public void confirmCancel() {
        require(status != null && !isTerminal(), "任务已结束");
        status = ImageGenStatus.CANCELLED;
        finishedAt = OffsetDateTime.now();
        clearLease();
        touch();
    }

    /** 租约过期：未超过最大尝试次数回到 queued。 */
    public void requeueAfterLeaseExpired() {
        require(status != null && status.leased(), "任务没有租约");
        status = ImageGenStatus.QUEUED;
        clearLease();
        touch();
    }

    /** 续租。 */
    public void renewLease(OffsetDateTime leaseUntil) {
        require(status != null && status.leased(), "任务没有租约");
        this.leaseUntil = leaseUntil;
        touch();
    }

    private void clearLease() {
        leaseUntil = null;
        workerId = null;
        workerBootId = null;
        leaseToken = null;
    }

    private void touch() {
        updatedAt = OffsetDateTime.now();
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public ImageGenStatus getStatus() { return status; }
    public void setStatus(ImageGenStatus status) { this.status = status; }
    public int getPriority() { return priority; }
    public void setPriority(int priority) { this.priority = priority; }
    public String getModelId() { return modelId; }
    public void setModelId(String modelId) { this.modelId = modelId; }
    public Long getBaseModelId() { return baseModelId; }
    public void setBaseModelId(Long baseModelId) { this.baseModelId = baseModelId; }
    public Long getVariantId() { return variantId; }
    public void setVariantId(Long variantId) { this.variantId = variantId; }
    public Long getAdapterArtifactId() { return adapterArtifactId; }
    public void setAdapterArtifactId(Long adapterArtifactId) { this.adapterArtifactId = adapterArtifactId; }
    public String getBaseModelUri() { return baseModelUri; }
    public void setBaseModelUri(String baseModelUri) { this.baseModelUri = baseModelUri; }
    public String getBaseDigest() { return baseDigest; }
    public void setBaseDigest(String baseDigest) { this.baseDigest = baseDigest; }
    public String getAdapterUri() { return adapterUri; }
    public void setAdapterUri(String adapterUri) { this.adapterUri = adapterUri; }
    public String getAdapterDigest() { return adapterDigest; }
    public void setAdapterDigest(String adapterDigest) { this.adapterDigest = adapterDigest; }
    public String getPrompt() { return prompt; }
    public void setPrompt(String prompt) { this.prompt = prompt; }
    public String getNegativePrompt() { return negativePrompt; }
    public void setNegativePrompt(String negativePrompt) { this.negativePrompt = negativePrompt; }
    public int getWidth() { return width; }
    public void setWidth(int width) { this.width = width; }
    public int getHeight() { return height; }
    public void setHeight(int height) { this.height = height; }
    public int getSteps() { return steps; }
    public void setSteps(int steps) { this.steps = steps; }
    public double getCfg() { return cfg; }
    public void setCfg(double cfg) { this.cfg = cfg; }
    public Long getSeed() { return seed; }
    public void setSeed(Long seed) { this.seed = seed; }
    public String getScheduler() { return scheduler; }
    public void setScheduler(String scheduler) { this.scheduler = scheduler; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public String getCreatedByName() { return createdByName; }
    public void setCreatedByName(String createdByName) { this.createdByName = createdByName; }
    public int getAttempts() { return attempts; }
    public void setAttempts(int attempts) { this.attempts = attempts; }
    public int getMaxAttempts() { return maxAttempts; }
    public void setMaxAttempts(int maxAttempts) { this.maxAttempts = maxAttempts; }
    public OffsetDateTime getLeaseUntil() { return leaseUntil; }
    public void setLeaseUntil(OffsetDateTime leaseUntil) { this.leaseUntil = leaseUntil; }
    public String getWorkerId() { return workerId; }
    public void setWorkerId(String workerId) { this.workerId = workerId; }
    public String getWorkerBootId() { return workerBootId; }
    public void setWorkerBootId(String workerBootId) { this.workerBootId = workerBootId; }
    public String getLeaseToken() { return leaseToken; }
    public void setLeaseToken(String leaseToken) { this.leaseToken = leaseToken; }
    public int getRecoveryCount() { return recoveryCount; }
    public void setRecoveryCount(int recoveryCount) { this.recoveryCount = recoveryCount; }
    public int getRecoveryPriority() { return recoveryPriority; }
    public void setRecoveryPriority(int recoveryPriority) { this.recoveryPriority = recoveryPriority; }
    public String getErrorCode() { return errorCode; }
    public void setErrorCode(String errorCode) { this.errorCode = errorCode; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public String getOutputBucket() { return outputBucket; }
    public void setOutputBucket(String outputBucket) { this.outputBucket = outputBucket; }
    public String getOutputKey() { return outputKey; }
    public void setOutputKey(String outputKey) { this.outputKey = outputKey; }
    public int getProgress() { return progress; }
    public void setProgress(int progress) { this.progress = progress; }
    public String getPhase() { return phase; }
    public void setPhase(String phase) { this.phase = phase; }
    public Integer getCurrentStep() { return currentStep; }
    public void setCurrentStep(Integer currentStep) { this.currentStep = currentStep; }
    public Integer getTotalSteps() { return totalSteps; }
    public void setTotalSteps(Integer totalSteps) { this.totalSteps = totalSteps; }
    public Integer getEtaSeconds() { return etaSeconds; }
    public void setEtaSeconds(Integer etaSeconds) { this.etaSeconds = etaSeconds; }
    public boolean isSnapshotEnabled() { return snapshotEnabled; }
    public void setSnapshotEnabled(boolean snapshotEnabled) { this.snapshotEnabled = snapshotEnabled; }
    public Integer getSnapshotIntervalSteps() { return snapshotIntervalSteps; }
    public void setSnapshotIntervalSteps(Integer snapshotIntervalSteps) { this.snapshotIntervalSteps = snapshotIntervalSteps; }
    public int getSnapshotMaxCount() { return snapshotMaxCount; }
    public void setSnapshotMaxCount(int snapshotMaxCount) { this.snapshotMaxCount = snapshotMaxCount; }
    public int getSnapshotCount() { return snapshotCount; }
    public void setSnapshotCount(int snapshotCount) { this.snapshotCount = snapshotCount; }
    public Long getLatestSnapshotId() { return latestSnapshotId; }
    public void setLatestSnapshotId(Long latestSnapshotId) { this.latestSnapshotId = latestSnapshotId; }
    public Integer getLatestSnapshotStep() { return latestSnapshotStep; }
    public void setLatestSnapshotStep(Integer latestSnapshotStep) { this.latestSnapshotStep = latestSnapshotStep; }
    public String getLatestSnapshotKey() { return latestSnapshotKey; }
    public void setLatestSnapshotKey(String latestSnapshotKey) { this.latestSnapshotKey = latestSnapshotKey; }
    public OffsetDateTime getCancelRequestedAt() { return cancelRequestedAt; }
    public void setCancelRequestedAt(OffsetDateTime cancelRequestedAt) { this.cancelRequestedAt = cancelRequestedAt; }
    public OffsetDateTime getHiddenAt() { return hiddenAt; }
    public void setHiddenAt(OffsetDateTime hiddenAt) { this.hiddenAt = hiddenAt; }
    public String getHiddenBy() { return hiddenBy; }
    public void setHiddenBy(String hiddenBy) { this.hiddenBy = hiddenBy; }
    public boolean isFavorite() { return favorite; }
    public void setFavorite(boolean favorite) { this.favorite = favorite; }
    public Long getRetryOfTaskId() { return retryOfTaskId; }
    public void setRetryOfTaskId(Long retryOfTaskId) { this.retryOfTaskId = retryOfTaskId; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(OffsetDateTime startedAt) { this.startedAt = startedAt; }
    public OffsetDateTime getFinishedAt() { return finishedAt; }
    public void setFinishedAt(OffsetDateTime finishedAt) { this.finishedAt = finishedAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
