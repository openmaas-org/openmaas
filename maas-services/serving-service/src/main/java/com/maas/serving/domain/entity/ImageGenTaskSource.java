/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.entity;

import java.time.OffsetDateTime;

/**
 * 图像生成任务来源与来源对照图。
 *
 * <p>分层：domain。任务与来源一对一；来源 URL 与来源对照图副本分开保存，来源对照图导入失败不影响生成任务。</p>
 */
public class ImageGenTaskSource {

    public static final String STATUS_NONE = "none";
    public static final String STATUS_PENDING = "pending";
    public static final String STATUS_READY = "ready";
    public static final String STATUS_FAILED = "failed";

    private Long taskId;
    private Long tenantId;
    private String sourceUrl;
    private String sourceDomain;
    private String sourceTitle;
    private String comparisonBucket;
    private String comparisonKey;
    private String comparisonContentType;
    private String comparisonChecksum;
    private Long comparisonSizeBytes;
    private Integer comparisonWidth;
    private Integer comparisonHeight;
    private String comparisonStatus = STATUS_NONE;
    private String errorMessage;
    private OffsetDateTime comparisonFetchedAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    /** 是否已有可读取的来源对照图副本。 */
    public boolean hasComparisonImage() {
        return STATUS_READY.equals(comparisonStatus) && comparisonBucket != null
                && comparisonKey != null;
    }

    /** 标记为待导入。 */
    public void markPending() {
        this.comparisonStatus = STATUS_PENDING;
        this.errorMessage = null;
        touch();
    }

    /** 标记来源对照图就绪。 */
    public void markReady(String bucket, String key, String contentType, String checksum,
                          Long sizeBytes, Integer width, Integer height) {
        this.comparisonBucket = bucket;
        this.comparisonKey = key;
        this.comparisonContentType = contentType;
        this.comparisonChecksum = checksum;
        this.comparisonSizeBytes = sizeBytes;
        this.comparisonWidth = width;
        this.comparisonHeight = height;
        this.comparisonStatus = STATUS_READY;
        this.errorMessage = null;
        this.comparisonFetchedAt = OffsetDateTime.now();
        touch();
    }

    /** 标记来源对照图导入失败，保留来源 URL。 */
    public void markFailed(String message) {
        this.comparisonStatus = STATUS_FAILED;
        this.errorMessage = message == null ? "来源对照图导入失败" : message;
        touch();
    }

    /** 清理来源对照图字段但保留来源 URL。 */
    public void clearComparison() {
        this.comparisonBucket = null;
        this.comparisonKey = null;
        this.comparisonContentType = null;
        this.comparisonChecksum = null;
        this.comparisonSizeBytes = null;
        this.comparisonWidth = null;
        this.comparisonHeight = null;
        this.comparisonFetchedAt = null;
        this.comparisonStatus = STATUS_NONE;
        this.errorMessage = null;
        touch();
    }

    private void touch() {
        this.updatedAt = OffsetDateTime.now();
    }

    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public String getSourceUrl() { return sourceUrl; }
    public void setSourceUrl(String sourceUrl) { this.sourceUrl = sourceUrl; }
    public String getSourceDomain() { return sourceDomain; }
    public void setSourceDomain(String sourceDomain) { this.sourceDomain = sourceDomain; }
    public String getSourceTitle() { return sourceTitle; }
    public void setSourceTitle(String sourceTitle) { this.sourceTitle = sourceTitle; }
    public String getComparisonBucket() { return comparisonBucket; }
    public void setComparisonBucket(String comparisonBucket) { this.comparisonBucket = comparisonBucket; }
    public String getComparisonKey() { return comparisonKey; }
    public void setComparisonKey(String comparisonKey) { this.comparisonKey = comparisonKey; }
    public String getComparisonContentType() { return comparisonContentType; }
    public void setComparisonContentType(String comparisonContentType) { this.comparisonContentType = comparisonContentType; }
    public String getComparisonChecksum() { return comparisonChecksum; }
    public void setComparisonChecksum(String comparisonChecksum) { this.comparisonChecksum = comparisonChecksum; }
    public Long getComparisonSizeBytes() { return comparisonSizeBytes; }
    public void setComparisonSizeBytes(Long comparisonSizeBytes) { this.comparisonSizeBytes = comparisonSizeBytes; }
    public Integer getComparisonWidth() { return comparisonWidth; }
    public void setComparisonWidth(Integer comparisonWidth) { this.comparisonWidth = comparisonWidth; }
    public Integer getComparisonHeight() { return comparisonHeight; }
    public void setComparisonHeight(Integer comparisonHeight) { this.comparisonHeight = comparisonHeight; }
    public String getComparisonStatus() { return comparisonStatus; }
    public void setComparisonStatus(String comparisonStatus) { this.comparisonStatus = comparisonStatus; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public OffsetDateTime getComparisonFetchedAt() { return comparisonFetchedAt; }
    public void setComparisonFetchedAt(OffsetDateTime comparisonFetchedAt) { this.comparisonFetchedAt = comparisonFetchedAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
