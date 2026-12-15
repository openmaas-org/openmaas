/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

/** 训练检查点元数据（training.checkpoint）。分层：infrastructure。 */
@TableName("checkpoint")
public class CheckpointPO {

    @TableId(type = IdType.INPUT)
    private Long id;
    private Long tenantId;
    private Long jobId;
    private Integer step;
    private Double epoch;
    private String uri;
    private Long sizeBytes;
    private Integer fileCount;
    private String checksum;
    private String device;
    private String manifestJson;
    private String source;
    private Boolean stale;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long v) { this.id = v; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long v) { this.tenantId = v; }
    public Long getJobId() { return jobId; }
    public void setJobId(Long v) { this.jobId = v; }
    public Integer getStep() { return step; }
    public void setStep(Integer v) { this.step = v; }
    public Double getEpoch() { return epoch; }
    public void setEpoch(Double v) { this.epoch = v; }
    public String getUri() { return uri; }
    public void setUri(String v) { this.uri = v; }
    public Long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(Long v) { this.sizeBytes = v; }
    public Integer getFileCount() { return fileCount; }
    public void setFileCount(Integer v) { this.fileCount = v; }
    public String getChecksum() { return checksum; }
    public void setChecksum(String v) { this.checksum = v; }
    public String getDevice() { return device; }
    public void setDevice(String v) { this.device = v; }
    public String getManifestJson() { return manifestJson; }
    public void setManifestJson(String v) { this.manifestJson = v; }
    public String getSource() { return source; }
    public void setSource(String v) { this.source = v; }
    public Boolean getStale() { return stale; }
    public void setStale(Boolean v) { this.stale = v; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime v) { this.createdAt = v; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime v) { this.updatedAt = v; }
}
