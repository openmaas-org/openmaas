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

/** 基础镜像 PO。 */
@TableName("base_image")
public class BaseImagePO {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String name;
    private String digest;
    private String repository;
    private String tag;
    private String sourceRef;
    private String localRef;
    private Long sizeBytes;
    private String description;
    private String labelsJson;
    private String source;
    private String license;
    private String lastUpdated;
    private String platformsJson;
    private String vendor;
    private String accelerator;
    private String status;
    private String category;
    private String framework;
    private String platform;
    private Integer recommended;
    private String pullStatus;
    private Long progressDoneBytes;
    private Long progressTotalBytes;
    private String catalogVersion;
    private String lockedDigest;
    private OffsetDateTime publishedAt;
    private Integer localAvailable;
    private OffsetDateTime scannedAt;
    private Integer componentCount;
    private Integer layerCount;
    private Integer vulnCount;
    private String scanStatus;
    private String contentScanStatus;
    private Boolean artifact;
    private OffsetDateTime contentScanAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private Long createdBy;
    private Long updatedBy;
    @TableLogic
    private Integer deleted;
    private Integer version;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDigest() { return digest; }
    public void setDigest(String digest) { this.digest = digest; }
    public String getRepository() { return repository; }
    public void setRepository(String repository) { this.repository = repository; }
    public String getTag() { return tag; }
    public void setTag(String tag) { this.tag = tag; }
    public String getSourceRef() { return sourceRef; }
    public void setSourceRef(String sourceRef) { this.sourceRef = sourceRef; }
    public String getLocalRef() { return localRef; }
    public void setLocalRef(String localRef) { this.localRef = localRef; }
    public Long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(Long sizeBytes) { this.sizeBytes = sizeBytes; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getLabelsJson() { return labelsJson; }
    public void setLabelsJson(String labelsJson) { this.labelsJson = labelsJson; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public String getLicense() { return license; }
    public void setLicense(String license) { this.license = license; }
    public String getLastUpdated() { return lastUpdated; }
    public void setLastUpdated(String lastUpdated) { this.lastUpdated = lastUpdated; }
    public String getPlatformsJson() { return platformsJson; }
    public void setPlatformsJson(String platformsJson) { this.platformsJson = platformsJson; }
    public String getVendor() { return vendor; }
    public void setVendor(String vendor) { this.vendor = vendor; }
    public String getAccelerator() { return accelerator; }
    public void setAccelerator(String accelerator) { this.accelerator = accelerator; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public OffsetDateTime getScannedAt() { return scannedAt; }
    public void setScannedAt(OffsetDateTime scannedAt) { this.scannedAt = scannedAt; }
    public Integer getComponentCount() { return componentCount; }
    public void setComponentCount(Integer componentCount) { this.componentCount = componentCount; }
    public Integer getLayerCount() { return layerCount; }
    public void setLayerCount(Integer layerCount) { this.layerCount = layerCount; }
    public Integer getVulnCount() { return vulnCount; }
    public void setVulnCount(Integer vulnCount) { this.vulnCount = vulnCount; }
    public String getScanStatus() { return scanStatus; }
    public void setScanStatus(String scanStatus) { this.scanStatus = scanStatus; }
    public String getContentScanStatus() { return contentScanStatus; }
    public void setContentScanStatus(String contentScanStatus) { this.contentScanStatus = contentScanStatus; }
    public OffsetDateTime getContentScanAt() { return contentScanAt; }
    public void setContentScanAt(OffsetDateTime contentScanAt) { this.contentScanAt = contentScanAt; }
    public Boolean getArtifact() { return artifact; }
    public void setArtifact(Boolean artifact) { this.artifact = artifact; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public Long getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(Long updatedBy) { this.updatedBy = updatedBy; }
    public Integer getDeleted() { return deleted; }
    public void setDeleted(Integer deleted) { this.deleted = deleted; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getFramework() { return framework; }
    public void setFramework(String framework) { this.framework = framework; }
    public String getPlatform() { return platform; }
    public void setPlatform(String platform) { this.platform = platform; }
    public Integer getRecommended() { return recommended; }
    public void setRecommended(Integer recommended) { this.recommended = recommended; }
    public String getPullStatus() { return pullStatus; }
    public void setPullStatus(String pullStatus) { this.pullStatus = pullStatus; }
    public Long getProgressDoneBytes() { return progressDoneBytes; }
    public void setProgressDoneBytes(Long progressDoneBytes) { this.progressDoneBytes = progressDoneBytes; }
    public Long getProgressTotalBytes() { return progressTotalBytes; }
    public void setProgressTotalBytes(Long progressTotalBytes) { this.progressTotalBytes = progressTotalBytes; }
    public String getCatalogVersion() { return catalogVersion; }
    public void setCatalogVersion(String catalogVersion) { this.catalogVersion = catalogVersion; }
    public String getLockedDigest() { return lockedDigest; }
    public void setLockedDigest(String lockedDigest) { this.lockedDigest = lockedDigest; }
    public OffsetDateTime getPublishedAt() { return publishedAt; }
    public void setPublishedAt(OffsetDateTime publishedAt) { this.publishedAt = publishedAt; }
    public Integer getLocalAvailable() { return localAvailable; }
    public void setLocalAvailable(Integer localAvailable) { this.localAvailable = localAvailable; }
}
