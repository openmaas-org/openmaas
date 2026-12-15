/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.entity;

import com.maas.basemodel.domain.statemachine.ModelPullStateMachine;
import com.maas.basemodel.domain.vo.PullEvent;
import com.maas.basemodel.domain.vo.PullStatus;
import com.maas.common.task.lifecycle.IllegalTransitionException;

import java.time.OffsetDateTime;

/**
 * 基模拉取任务聚合根。
 *
 * <p>分层：domain。承载拉取任务的状态机与进度计算；进度百分比等原子逻辑内聚于此，
 * 不在 app 层散落。</p>
 * <p>状态迁移：pending→running→succeeded/failed；pending/running→cancelled。</p>
 */
public class ModelPullTask {

    private Long id;
    private Long baseModelId;
    private String source;
    private String repoId;
    private String revision;
    private String mirrorEndpoint;
    private PullStatus status;
    private Integer progress;
    private Long totalBytes;
    private Long downloadedBytes;
    private Long reusedBytes;
    private Integer totalFiles;
    private Integer completedFiles;
    private String outputUri;
    private String filesJson;
    private String excludePatterns;
    private String errorMessage;
    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private Integer retryCount;
    private Integer version;

    /** 是否为终态。 */
    public boolean isTerminal() {
        return status.isTerminal();
    }

    /**
     * 受理并进入 running。
     *
     * @throws IllegalStateException 非 pending 状态时
     */
    public void markRunning() {
        transition(PullEvent.ACCEPT);
        this.errorMessage = null;   // 重新运行清除历史错误（如上次失败原因）
        this.startedAt = OffsetDateTime.now();
    }

    /**
     * 更新下载进度（字节与文件计数）。
     *
     * @param downloadedBytes 已下载字节
     * @param totalBytes      总字节
     * @param completedFiles  已完成文件数
     * @param totalFiles      文件总数
     * @throws IllegalStateException 终态时
     */
    public void updateProgress(Long downloadedBytes, Long totalBytes, Integer completedFiles, Integer totalFiles) {
        if (isTerminal()) {
            throw new IllegalStateException("task already terminal: " + status);
        }
        if (totalBytes != null && totalBytes > 0) {
            this.totalBytes = totalBytes;
        }
        if (downloadedBytes != null) {
            long capped = this.totalBytes != null && this.totalBytes > 0
                    ? Math.min(downloadedBytes, this.totalBytes) : downloadedBytes;
            long prev = this.downloadedBytes == null ? 0L : this.downloadedBytes;
            this.downloadedBytes = Math.max(prev, capped);   // 单调不回退（恢复重派防 0 覆盖）
        }
        if (completedFiles != null) {
            int prev = this.completedFiles == null ? 0 : this.completedFiles;
            this.completedFiles = Math.max(prev, completedFiles);
        }
        if (totalFiles != null) {
            this.totalFiles = totalFiles;
        }
        this.progress = calcProgress();
    }

    /**
     * 标记成功并回写产物前缀。
     *
     * @param outputUri MinIO 前缀
     * @throws IllegalStateException 非 running 状态时
     */
    public void markSucceeded(String outputUri) {
        transition(PullEvent.COMPLETE);
        this.outputUri = outputUri;
        this.progress = 100;
        this.errorMessage = null;   // 成功清除历史错误
        this.finishedAt = OffsetDateTime.now();
    }

    /**
     * 暂停：pending/running → paused（保留进度/staging）。
     *
     * @throws IllegalStateException 非 pending/running 时
     */
    public void markPaused() {
        transition(PullEvent.PAUSE);
    }

    /**
     * 恢复：paused → pending（重新下发，staging 续传）。
     *
     * @throws IllegalStateException 非 paused 时
     */
    public void markResumed() {
        transition(PullEvent.RESUME);
        this.errorMessage = null;   // 恢复/重试清除历史错误
        this.startedAt = null;
    }

    /**
     * 重试：失败/取消 → pending（保留进度/staging，清空错误与结束时间）。
     *
     * @throws IllegalStateException 非 failed/cancelled 时
     */
    public void markRetry() {
        transition(PullEvent.RETRY);
        this.retryCount = (retryCount == null ? 0 : retryCount) + 1;
        this.errorMessage = null;
        this.finishedAt = null;
        this.startedAt = null;
    }

    /** 重试耗尽（FAILED → ABANDONED，终态）。 */
    public void markRetryExhausted(String reason) {
        transition(PullEvent.RETRY_EXHAUSTED);
        this.errorMessage = reason;
        this.finishedAt = OffsetDateTime.now();
    }

    /**
     * 标记失败。
     *
     * @param errorMessage 失败原因
     * @throws IllegalStateException 终态时
     */
    public void markFailed(String errorMessage) {
        transition(PullEvent.FAIL);
        this.errorMessage = errorMessage;
        this.finishedAt = OffsetDateTime.now();
    }

    /**
     * 请求取消；仅 pending/running 可取消。
     *
     * @throws IllegalStateException 终态时
     */
    public void requestCancel() {
        if (isTerminal()) {
            throw new IllegalStateException("task already terminal: " + status);
        }
    }

    /** 标记已取消（收到 puller 回执后调用）。 */
    public void markCancelled() {
        transition(PullEvent.CANCEL);
        this.finishedAt = OffsetDateTime.now();
    }

    /** 按已下载字节计算百分比，封顶 99 直到成功。 */
    private int calcProgress() {
        if (totalBytes == null || totalBytes <= 0 || downloadedBytes == null) {
            return 0;
        }
        long pct = downloadedBytes * 100 / totalBytes;
        return (int) Math.min(99, Math.max(0, pct));
    }

    /** 按状态机迁移（非法转换转 IllegalStateException，保持既有异常契约）。 */
    private void transition(PullEvent event) {
        try {
            this.status = ModelPullStateMachine.INSTANCE.transition(status, event);
        } catch (IllegalTransitionException ex) {
            throw new IllegalStateException(ex.getMessage());
        }
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getBaseModelId() {
        return baseModelId;
    }

    public void setBaseModelId(Long baseModelId) {
        this.baseModelId = baseModelId;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public String getRepoId() {
        return repoId;
    }

    public void setRepoId(String repoId) {
        this.repoId = repoId;
    }

    public String getRevision() {
        return revision;
    }

    public void setRevision(String revision) {
        this.revision = revision;
    }

    public String getMirrorEndpoint() {
        return mirrorEndpoint;
    }

    public void setMirrorEndpoint(String mirrorEndpoint) {
        this.mirrorEndpoint = mirrorEndpoint;
    }

    public PullStatus getStatus() {
        return status;
    }

    public void setStatus(PullStatus status) {
        this.status = status;
    }

    public Integer getProgress() {
        return progress;
    }

    public void setProgress(Integer progress) {
        this.progress = progress;
    }

    public Long getTotalBytes() {
        return totalBytes;
    }

    public void setTotalBytes(Long totalBytes) {
        this.totalBytes = totalBytes;
    }

    public Long getReusedBytes() { return reusedBytes; }
    public void setReusedBytes(Long reusedBytes) { this.reusedBytes = reusedBytes; }
    public Long getDownloadedBytes() {
        return downloadedBytes;
    }

    public void setDownloadedBytes(Long downloadedBytes) {
        this.downloadedBytes = downloadedBytes;
    }

    public Integer getTotalFiles() {
        return totalFiles;
    }

    public void setTotalFiles(Integer totalFiles) {
        this.totalFiles = totalFiles;
    }

    public Integer getCompletedFiles() {
        return completedFiles;
    }

    public void setCompletedFiles(Integer completedFiles) {
        this.completedFiles = completedFiles;
    }

    public String getOutputUri() {
        return outputUri;
    }

    public void setOutputUri(String outputUri) {
        this.outputUri = outputUri;
    }

    public String getFilesJson() {
        return filesJson;
    }

    public void setFilesJson(String filesJson) {
        this.filesJson = filesJson;
    }

    public String getExcludePatterns() {
        return excludePatterns;
    }

    public void setExcludePatterns(String excludePatterns) {
        this.excludePatterns = excludePatterns;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public OffsetDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(OffsetDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public OffsetDateTime getFinishedAt() {
        return finishedAt;
    }

    public void setFinishedAt(OffsetDateTime finishedAt) {
        this.finishedAt = finishedAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Integer getRetryCount() { return retryCount; }
    public void setRetryCount(Integer retryCount) { this.retryCount = retryCount; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
}
