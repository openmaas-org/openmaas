package com.maas.basemodel.domain.entity;

import com.maas.basemodel.domain.statemachine.AssetScanStateMachine;
import com.maas.basemodel.domain.vo.AssetScanEvent;
import com.maas.basemodel.domain.vo.AssetScanStatus;
import com.maas.common.task.lifecycle.IllegalTransitionException;

import java.time.OffsetDateTime;

/** 基模收尾扫描任务聚合根。 */
public class ModelAssetScanTask {

    private Long id;
    private Long baseModelId;
    private String revision;
    private String storagePrefix;
    private AssetScanStatus status;
    private Integer progress;
    private Integer retryCount;
    private String errorMessage;
    private String summaryJson;
    private String reportUri;
    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private Integer version;

    /** 是否终态。 */
    public boolean isTerminal() { return status.isTerminal(); }

    /** 进入运行。 */
    public void markRunning() {
        transition(AssetScanEvent.ACCEPT);
        this.startedAt = OffsetDateTime.now();
        this.errorMessage = null;
    }

    /** 成功。 */
    public void markSucceeded() {
        transition(AssetScanEvent.COMPLETE);
        this.progress = 100;
        this.finishedAt = OffsetDateTime.now();
    }

    /** 失败（非终态）。 */
    public void markFailed(String error) {
        transition(AssetScanEvent.FAIL);
        this.errorMessage = error;
        this.finishedAt = OffsetDateTime.now();
    }

    /** 取消。 */
    public void markCancelled() {
        transition(AssetScanEvent.CANCEL);
        this.finishedAt = OffsetDateTime.now();
    }

    /** 重试（FAILED → PENDING，计数 +1）。 */
    public void markRetry() {
        transition(AssetScanEvent.RETRY);
        this.retryCount = (retryCount == null ? 0 : retryCount) + 1;
        this.errorMessage = null;
        this.startedAt = null;
        this.finishedAt = null;
    }

    /** 重试耗尽（终态）。 */
    public void markRetryExhausted(String reason) {
        transition(AssetScanEvent.RETRY_EXHAUSTED);
        this.errorMessage = reason;
        this.finishedAt = OffsetDateTime.now();
    }

    private void transition(AssetScanEvent event) {
        try {
            this.status = AssetScanStateMachine.INSTANCE.transition(status, event);
        } catch (IllegalTransitionException ex) {
            throw new IllegalStateException(ex.getMessage());
        }
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getBaseModelId() { return baseModelId; }
    public void setBaseModelId(Long baseModelId) { this.baseModelId = baseModelId; }
    public String getRevision() { return revision; }
    public void setRevision(String revision) { this.revision = revision; }
    public String getStoragePrefix() { return storagePrefix; }
    public void setStoragePrefix(String storagePrefix) { this.storagePrefix = storagePrefix; }
    public AssetScanStatus getStatus() { return status; }
    public void setStatus(AssetScanStatus status) { this.status = status; }
    public Integer getProgress() { return progress; }
    public void setProgress(Integer progress) { this.progress = progress; }
    public Integer getRetryCount() { return retryCount; }
    public void setRetryCount(Integer retryCount) { this.retryCount = retryCount; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public String getSummaryJson() { return summaryJson; }
    public String getReportUri() { return reportUri; }
    public void setReportUri(String reportUri) { this.reportUri = reportUri; }
    public void setSummaryJson(String summaryJson) { this.summaryJson = summaryJson; }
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
}
