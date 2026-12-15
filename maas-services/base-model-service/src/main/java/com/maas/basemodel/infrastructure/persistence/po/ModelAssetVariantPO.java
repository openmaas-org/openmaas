package com.maas.basemodel.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;

import java.time.OffsetDateTime;

/** 基模变体资产 PO。 */
@TableName("model_asset_variant")
public class ModelAssetVariantPO {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long tenantId;
    private Long baseModelId;
    private String revision;
    private String variant;
    private String storagePrefix;
    private String entryPath;
    private String entryDigest;
    private String status;
    private String disposition;
    private String role;
    private Integer retryCount;
    private String architectureJson;
    private String quantizationJson;
    private String licenseJson;
    private String provenanceJson;
    private String compatibilityJson;
    private String securityJson;
    private String checksJson;
    private String errorJson;
    private String reasonJson;
    private String reportUri;
    /** 变体文件总大小（字节，扫描时汇总 files[].size）。 */
    private Long sizeBytes;
    private String errorMessage;
    private OffsetDateTime ackedAt;
    private Long ackedBy;
    private String ackNote;
    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;
    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updatedAt;
    private Long createdBy;
    private Long updatedBy;
    @TableLogic
    private Integer deleted;
    @Version
    private Integer version;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public Long getBaseModelId() { return baseModelId; }
    public void setBaseModelId(Long baseModelId) { this.baseModelId = baseModelId; }
    public String getRevision() { return revision; }
    public void setRevision(String revision) { this.revision = revision; }
    public String getVariant() { return variant; }
    public void setVariant(String variant) { this.variant = variant; }
    public String getStoragePrefix() { return storagePrefix; }
    public void setStoragePrefix(String storagePrefix) { this.storagePrefix = storagePrefix; }
    public String getEntryPath() { return entryPath; }
    public void setEntryPath(String entryPath) { this.entryPath = entryPath; }
    public String getEntryDigest() { return entryDigest; }
    public void setEntryDigest(String entryDigest) { this.entryDigest = entryDigest; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getDisposition() { return disposition; }
    public void setDisposition(String disposition) { this.disposition = disposition; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public Integer getRetryCount() { return retryCount; }
    public void setRetryCount(Integer retryCount) { this.retryCount = retryCount; }
    public String getArchitectureJson() { return architectureJson; }
    public void setArchitectureJson(String architectureJson) { this.architectureJson = architectureJson; }
    public String getQuantizationJson() { return quantizationJson; }
    public void setQuantizationJson(String quantizationJson) { this.quantizationJson = quantizationJson; }
    public String getLicenseJson() { return licenseJson; }
    public void setLicenseJson(String licenseJson) { this.licenseJson = licenseJson; }
    public String getProvenanceJson() { return provenanceJson; }
    public void setProvenanceJson(String provenanceJson) { this.provenanceJson = provenanceJson; }
    public String getCompatibilityJson() { return compatibilityJson; }
    public void setCompatibilityJson(String compatibilityJson) { this.compatibilityJson = compatibilityJson; }
    public String getSecurityJson() { return securityJson; }
    public void setSecurityJson(String securityJson) { this.securityJson = securityJson; }
    public String getChecksJson() { return checksJson; }
    public void setChecksJson(String checksJson) { this.checksJson = checksJson; }
    public String getErrorJson() { return errorJson; }
    public String getReasonJson() { return reasonJson; }
    public void setReasonJson(String reasonJson) { this.reasonJson = reasonJson; }
    public void setErrorJson(String errorJson) { this.errorJson = errorJson; }
    public String getReportUri() { return reportUri; }
    public void setReportUri(String reportUri) { this.reportUri = reportUri; }

    public Long getSizeBytes() { return sizeBytes; }

    public void setSizeBytes(Long sizeBytes) { this.sizeBytes = sizeBytes; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public OffsetDateTime getAckedAt() { return ackedAt; }
    public void setAckedAt(OffsetDateTime ackedAt) { this.ackedAt = ackedAt; }
    public Long getAckedBy() { return ackedBy; }
    public void setAckedBy(Long ackedBy) { this.ackedBy = ackedBy; }
    public String getAckNote() { return ackNote; }
    public void setAckNote(String ackNote) { this.ackNote = ackNote; }
    public OffsetDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(OffsetDateTime startedAt) { this.startedAt = startedAt; }
    public OffsetDateTime getFinishedAt() { return finishedAt; }
    public void setFinishedAt(OffsetDateTime finishedAt) { this.finishedAt = finishedAt; }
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
}
