/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.entity;

import java.time.OffsetDateTime;

/**
 * 图像生成条件参考图。
 *
 * <p>P1 只支持每任务一张 subject 条件图；该图参与生成，与来源对照图完全分离。</p>
 */
public class ImageGenTaskCondition {

    public static final String ROLE_SUBJECT = "subject";
    public static final String STATUS_READY = "ready";
    public static final String STATUS_FAILED = "failed";

    private Long id;
    private Long tenantId;
    private Long taskId;
    private String role = ROLE_SUBJECT;
    private String bucket;
    private String objectKey;
    private String contentType;
    private String checksum;
    private Long sizeBytes;
    private Integer width;
    private Integer height;
    private String status = STATUS_READY;
    private String errorMessage;
    private String preprocessVersion = "native_v1";
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    /** 是否可参与生成。 */
    public boolean isReady() {
        return STATUS_READY.equals(status) && bucket != null && objectKey != null;
    }

    /** 标记失败。 */
    public void markFailed(String message) {
        this.status = STATUS_FAILED;
        this.errorMessage = message;
        this.updatedAt = OffsetDateTime.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getBucket() { return bucket; }
    public void setBucket(String bucket) { this.bucket = bucket; }
    public String getObjectKey() { return objectKey; }
    public void setObjectKey(String objectKey) { this.objectKey = objectKey; }
    public String getContentType() { return contentType; }
    public void setContentType(String contentType) { this.contentType = contentType; }
    public String getChecksum() { return checksum; }
    public void setChecksum(String checksum) { this.checksum = checksum; }
    public Long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(Long sizeBytes) { this.sizeBytes = sizeBytes; }
    public Integer getWidth() { return width; }
    public void setWidth(Integer width) { this.width = width; }
    public Integer getHeight() { return height; }
    public void setHeight(Integer height) { this.height = height; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public String getPreprocessVersion() { return preprocessVersion; }
    public void setPreprocessVersion(String preprocessVersion) { this.preprocessVersion = preprocessVersion; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
