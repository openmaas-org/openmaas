/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.entity;

import com.maas.dataset.domain.vo.DatasetTransformStatus;

import java.time.OffsetDateTime;

/** 数据集派生处理任务聚合根。 */
public class DatasetTransformTask {

    private Long id;
    private Long datasetId;
    private Integer sourceVersion;
    private String outputPrefix;
    private String opsJson;
    private DatasetTransformStatus status;
    private Integer progress;
    private Integer retryCount;
    private String errorMessage;
    private String reportJson;
    private Long derivedDatasetId;
    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private Integer version;

    /** 是否终态。 */
    public boolean isTerminal() {
        return status != null && status.isTerminal();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getDatasetId() { return datasetId; }
    public void setDatasetId(Long datasetId) { this.datasetId = datasetId; }
    public Integer getSourceVersion() { return sourceVersion; }
    public void setSourceVersion(Integer sourceVersion) { this.sourceVersion = sourceVersion; }
    public String getOutputPrefix() { return outputPrefix; }
    public void setOutputPrefix(String outputPrefix) { this.outputPrefix = outputPrefix; }
    public String getOpsJson() { return opsJson; }
    public void setOpsJson(String opsJson) { this.opsJson = opsJson; }
    public DatasetTransformStatus getStatus() { return status; }
    public void setStatus(DatasetTransformStatus status) { this.status = status; }
    public Integer getProgress() { return progress; }
    public void setProgress(Integer progress) { this.progress = progress; }
    public Integer getRetryCount() { return retryCount; }
    public void setRetryCount(Integer retryCount) { this.retryCount = retryCount; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public String getReportJson() { return reportJson; }
    public void setReportJson(String reportJson) { this.reportJson = reportJson; }
    public Long getDerivedDatasetId() { return derivedDatasetId; }
    public void setDerivedDatasetId(Long derivedDatasetId) { this.derivedDatasetId = derivedDatasetId; }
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
