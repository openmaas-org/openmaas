package com.maas.basemodel.domain.entity;

import com.maas.basemodel.domain.vo.AssetVariantStatus;

import java.time.OffsetDateTime;

/** 基模变体资产聚合根（元数据/扫描/合规；Phase 1 运行时回填）。 */
public class ModelAssetVariant {

    private Long id;
    private Long baseModelId;
    private String revision;
    private String variant;
    private String storagePrefix;
    /** 变体入口文件相对路径（单文件权重）。 */
    private String entryPath;
    /** 变体入口文件 sha256（hex）。 */
    private String entryDigest;
    private AssetVariantStatus status;
    private String disposition;
    private String role = "model";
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
    /** 变体文件总大小（字节）。 */
    private Long sizeBytes;
    private String errorMessage;
    private OffsetDateTime ackedAt;
    private Long ackedBy;
    private String ackNote;
    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private Integer version;

    public boolean isTerminal() { return status != null && status.isTerminal(); }

    /**
     * 是否可调度：ready（合规通过）或 warn 且已人工确认（acked）。
     *
     * <p>block/quarantine 一律不可调度；failed/abandoned 亦不可。</p>
     */
    public boolean schedulable() {
        if ("component".equalsIgnoreCase(getRole())) {
            return false;   // 管线子组件默认不可单独调度
        }
        if (status == null || "block".equalsIgnoreCase(disposition)
                || "quarantine".equalsIgnoreCase(disposition)) {
            return false;
        }
        if (status == AssetVariantStatus.READY) {
            return true;
        }
        if (status == AssetVariantStatus.WARN) {
            return ackedAt != null;
        }
        return false;
    }

    /** 是否等待人工确认（warn 未 ack）。 */
    public boolean awaitingAck() {
        return status == AssetVariantStatus.WARN && ackedAt == null;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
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
    public AssetVariantStatus getStatus() { return status; }
    public void setStatus(AssetVariantStatus status) { this.status = status; }
    public String getDisposition() { return disposition; }
    public void setDisposition(String disposition) { this.disposition = disposition; }
    public String getRole() { return role == null ? "model" : role; }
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
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
}
