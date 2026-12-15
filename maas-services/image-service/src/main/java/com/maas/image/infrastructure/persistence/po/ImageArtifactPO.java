/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

/** 镜像产物 PO。 */
@TableName("image_artifact")
public class ImageArtifactPO {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long tenantId;
    private Long buildId;
    private String repository;
    private String tag;
    private String digest;
    private String platformsJson;
    private Long sizeBytes;
    private String labelsJson;
    private String sbomJson;
    private String scanJson;
    private String signature;
    private OffsetDateTime builtAt;
    private OffsetDateTime createdAt;
    @TableLogic
    private Integer deleted;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public Long getBuildId() { return buildId; }
    public void setBuildId(Long buildId) { this.buildId = buildId; }
    public String getRepository() { return repository; }
    public void setRepository(String repository) { this.repository = repository; }
    public String getTag() { return tag; }
    public void setTag(String tag) { this.tag = tag; }
    public String getDigest() { return digest; }
    public void setDigest(String digest) { this.digest = digest; }
    public String getPlatformsJson() { return platformsJson; }
    public void setPlatformsJson(String platformsJson) { this.platformsJson = platformsJson; }
    public Long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(Long sizeBytes) { this.sizeBytes = sizeBytes; }
    public String getSbomJson() { return sbomJson; }
    public void setSbomJson(String sbomJson) { this.sbomJson = sbomJson; }
    public String getScanJson() { return scanJson; }
    public void setScanJson(String scanJson) { this.scanJson = scanJson; }
    public String getSignature() { return signature; }
    public void setSignature(String signature) { this.signature = signature; }
    public String getLabelsJson() { return labelsJson; }
    public void setLabelsJson(String labelsJson) { this.labelsJson = labelsJson; }
    public OffsetDateTime getBuiltAt() { return builtAt; }
    public void setBuiltAt(OffsetDateTime builtAt) { this.builtAt = builtAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public Integer getDeleted() { return deleted; }
    public void setDeleted(Integer deleted) { this.deleted = deleted; }
}
