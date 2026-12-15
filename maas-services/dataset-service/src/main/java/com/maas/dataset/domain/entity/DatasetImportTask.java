/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.entity;

import com.maas.dataset.domain.statemachine.DatasetImportStateMachine;
import com.maas.dataset.domain.vo.ImportEvent;
import com.maas.dataset.domain.vo.ImportStatus;

import java.time.OffsetDateTime;

/**
 * 数据集导入任务聚合根。
 *
 * <p>分层：domain。状态事实来源；由 dataset-importer 运行时执行，结果回写 datasets。</p>
 */
public class DatasetImportTask {

    private Long id;
    private Long datasetId;
    private String source;
    private String repoId;
    private String revision;
    private String filesJson;
    private ImportStatus status;
    private Integer progress;
    private Long downloadedBytes;
    private Long totalBytes;
    private Long reusedBytes;
    private Integer completedFiles;
    private Integer totalFiles;
    private String outputUri;
    private String errorMessage;
    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private Integer version;
    private Integer retryCount;

    /** 是否终态。 */
    public boolean isTerminal() {
        return status.isTerminal();
    }

    /** 进入运行（PENDING → RUNNING，幂等）。 */
    public void markRunning() {
        if (status == ImportStatus.RUNNING) {
            return;
        }
        this.status = DatasetImportStateMachine.INSTANCE.transition(status, ImportEvent.ACCEPT);
        this.startedAt = OffsetDateTime.now();
    }

    /**
     * 标记成功并记录产物。
     *
     * @param outputUri 产物前缀
     * @param sizeBytes 总体积
     */
    public void markSucceeded(String outputUri, Long sizeBytes) {
        if (status != ImportStatus.SUCCEEDED) {
            this.status = DatasetImportStateMachine.INSTANCE.transition(status, ImportEvent.COMPLETE);
        }
        this.outputUri = outputUri;
        this.progress = 100;
        if (sizeBytes != null) {
            this.totalBytes = sizeBytes;
            this.downloadedBytes = sizeBytes;
        }
        this.finishedAt = OffsetDateTime.now();
    }

    /** 标记失败（FAILED 非终态，可重试）。 */
    public void markFailed(String errorMessage) {
        if (status != ImportStatus.FAILED) {
            this.status = DatasetImportStateMachine.INSTANCE.transition(status, ImportEvent.FAIL);
        }
        this.errorMessage = errorMessage;
        this.finishedAt = OffsetDateTime.now();
    }

    /** 标记暂停（保留断点，可恢复续传）。 */
    public void markPaused() {
        if (status != ImportStatus.PAUSED) {
            this.status = DatasetImportStateMachine.INSTANCE.transition(status, ImportEvent.PAUSE);
        }
    }

    /** 标记恢复（PAUSED → PENDING，重新下发续传）。 */
    public void markResumed() {
        this.status = DatasetImportStateMachine.INSTANCE.transition(status, ImportEvent.RESUME);
        this.finishedAt = null;
        this.startedAt = null;
    }

    /** 重试（FAILED → PENDING，清空错误）。 */
    public void markRetry() {
        this.status = DatasetImportStateMachine.INSTANCE.transition(status, ImportEvent.RETRY);
        this.errorMessage = null;
        this.finishedAt = null;
        this.startedAt = null;
    }

    /** 重试耗尽（FAILED → ABANDONED，终态）。 */
    public void markRetryExhausted(String reason) {
        this.status = DatasetImportStateMachine.INSTANCE.transition(status, ImportEvent.RETRY_EXHAUSTED);
        this.errorMessage = reason;
        this.finishedAt = OffsetDateTime.now();
    }

    /** 取消（仅非终态）。 */
    public void cancel() {
        if (isTerminal()) {
            return;
        }
        this.status = DatasetImportStateMachine.INSTANCE.transition(status, ImportEvent.CANCEL);
        this.finishedAt = OffsetDateTime.now();
    }

    /** 更新进度（字节驱动、单调不回退；无字节时回退上报百分比）。 */
    public void updateProgress(Integer progress, Long downloadedBytes, Long totalBytes,
                               Integer completedFiles, Integer totalFiles, Long reusedBytes) {
        if (totalBytes != null && totalBytes > 0) {
            this.totalBytes = totalBytes;
        }
        if (downloadedBytes != null) {
            long capped = this.totalBytes != null && this.totalBytes > 0
                    ? Math.min(downloadedBytes, this.totalBytes) : downloadedBytes;
            long prev = this.downloadedBytes == null ? 0L : this.downloadedBytes;
            this.downloadedBytes = Math.max(prev, capped);
        }
        if (completedFiles != null) {
            int prev = this.completedFiles == null ? 0 : this.completedFiles;
            this.completedFiles = Math.max(prev, completedFiles);
        }
        if (totalFiles != null) {
            this.totalFiles = totalFiles;
        }
        if (reusedBytes != null) {
            long prev = this.reusedBytes == null ? 0L : this.reusedBytes;
            this.reusedBytes = Math.max(prev, reusedBytes);
        }
        if (this.totalBytes != null && this.totalBytes > 0 && this.downloadedBytes != null) {
            this.progress = (int) Math.min(99L, this.downloadedBytes * 100L / this.totalBytes);
        } else if (progress != null) {
            this.progress = Math.max(0, Math.min(progress, 100));
        }
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getDatasetId() { return datasetId; }
    public void setDatasetId(Long datasetId) { this.datasetId = datasetId; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public String getRepoId() { return repoId; }
    public void setRepoId(String repoId) { this.repoId = repoId; }
    public String getRevision() { return revision; }
    public void setRevision(String revision) { this.revision = revision; }
    public String getFilesJson() { return filesJson; }
    public void setFilesJson(String filesJson) { this.filesJson = filesJson; }
    public ImportStatus getStatus() { return status; }
    public void setStatus(ImportStatus status) { this.status = status; }
    public Integer getProgress() { return progress; }
    public void setProgress(Integer progress) { this.progress = progress; }
    public Long getDownloadedBytes() { return downloadedBytes; }
    public void setDownloadedBytes(Long downloadedBytes) { this.downloadedBytes = downloadedBytes; }
    public Long getTotalBytes() { return totalBytes; }
    public Long getReusedBytes() { return reusedBytes; }
    public void setReusedBytes(Long reusedBytes) { this.reusedBytes = reusedBytes; }
    public void setTotalBytes(Long totalBytes) { this.totalBytes = totalBytes; }
    public Integer getCompletedFiles() { return completedFiles; }
    public void setCompletedFiles(Integer completedFiles) { this.completedFiles = completedFiles; }
    public Integer getTotalFiles() { return totalFiles; }
    public void setTotalFiles(Integer totalFiles) { this.totalFiles = totalFiles; }
    public String getOutputUri() { return outputUri; }
    public void setOutputUri(String outputUri) { this.outputUri = outputUri; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public OffsetDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(OffsetDateTime startedAt) { this.startedAt = startedAt; }
    public OffsetDateTime getFinishedAt() { return finishedAt; }
    public void setFinishedAt(OffsetDateTime finishedAt) { this.finishedAt = finishedAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public Integer getRetryCount() { return retryCount; }
    public void setRetryCount(Integer retryCount) { this.retryCount = retryCount; }
}
