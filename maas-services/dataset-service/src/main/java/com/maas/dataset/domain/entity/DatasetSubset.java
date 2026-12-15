/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.entity;

import com.maas.dataset.domain.vo.DatasetSubsetKind;
import com.maas.dataset.domain.vo.DatasetSubsetStatus;
import com.maas.dataset.domain.vo.DatasetSubsetStrategy;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 数据集子集聚合根（train/val/test/自定义）。 */
public class DatasetSubset {

    private Long id;
    private Long datasetId;
    private Integer datasetVersion;
    private String name;
    private DatasetSubsetKind kind;
    private DatasetSubsetStrategy strategy;
    private String selectionJson;
    private BigDecimal ratio;
    private Long sampleCount;
    private Long fileCount;
    private Long sizeBytes;
    private DatasetSubsetStatus status;
    private String materializedUri;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private Integer version;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getDatasetId() { return datasetId; }
    public void setDatasetId(Long datasetId) { this.datasetId = datasetId; }
    public Integer getDatasetVersion() { return datasetVersion; }
    public void setDatasetVersion(Integer datasetVersion) { this.datasetVersion = datasetVersion; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public DatasetSubsetKind getKind() { return kind; }
    public void setKind(DatasetSubsetKind kind) { this.kind = kind; }
    public DatasetSubsetStrategy getStrategy() { return strategy; }
    public void setStrategy(DatasetSubsetStrategy strategy) { this.strategy = strategy; }
    public String getSelectionJson() { return selectionJson; }
    public void setSelectionJson(String selectionJson) { this.selectionJson = selectionJson; }
    public BigDecimal getRatio() { return ratio; }
    public void setRatio(BigDecimal ratio) { this.ratio = ratio; }
    public Long getSampleCount() { return sampleCount; }
    public void setSampleCount(Long sampleCount) { this.sampleCount = sampleCount; }
    public Long getFileCount() { return fileCount; }
    public void setFileCount(Long fileCount) { this.fileCount = fileCount; }
    public Long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(Long sizeBytes) { this.sizeBytes = sizeBytes; }
    public DatasetSubsetStatus getStatus() { return status; }
    public void setStatus(DatasetSubsetStatus status) { this.status = status; }
    public String getMaterializedUri() { return materializedUri; }
    public void setMaterializedUri(String materializedUri) { this.materializedUri = materializedUri; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
}
