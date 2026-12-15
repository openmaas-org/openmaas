/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.entity;

import java.time.OffsetDateTime;

/**
 * 图像生成过程快照（中间 latents 解码后的 PNG）。
 *
 * <p>分层：domain。快照只读，随任务保留；不单独设置保留期。</p>
 */
public class ImageGenTaskSnapshot {

    private Long id;
    private Long tenantId;
    private Long taskId;
    private int step;
    private int totalSteps;
    private String bucket;
    private String objectKey;
    private String checksum;
    private Long sizeBytes;
    private String triggerType;
    private OffsetDateTime createdAt;

    /** 创建快照元数据。 */
    public static ImageGenTaskSnapshot create(Long tenantId, Long taskId, int step,
                                              int totalSteps, String bucket, String objectKey,
                                              String checksum, Long sizeBytes) {
        ImageGenTaskSnapshot snapshot = new ImageGenTaskSnapshot();
        snapshot.tenantId = tenantId;
        snapshot.taskId = taskId;
        snapshot.step = step;
        snapshot.totalSteps = totalSteps;
        snapshot.bucket = bucket;
        snapshot.objectKey = objectKey;
        snapshot.checksum = checksum;
        snapshot.sizeBytes = sizeBytes;
        snapshot.triggerType = "interval";
        snapshot.createdAt = OffsetDateTime.now();
        return snapshot;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public int getStep() { return step; }
    public void setStep(int step) { this.step = step; }
    public int getTotalSteps() { return totalSteps; }
    public void setTotalSteps(int totalSteps) { this.totalSteps = totalSteps; }
    public String getBucket() { return bucket; }
    public void setBucket(String bucket) { this.bucket = bucket; }
    public String getObjectKey() { return objectKey; }
    public void setObjectKey(String objectKey) { this.objectKey = objectKey; }
    public String getChecksum() { return checksum; }
    public void setChecksum(String checksum) { this.checksum = checksum; }
    public Long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(Long sizeBytes) { this.sizeBytes = sizeBytes; }
    public String getTriggerType() { return triggerType; }
    public void setTriggerType(String triggerType) { this.triggerType = triggerType; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
