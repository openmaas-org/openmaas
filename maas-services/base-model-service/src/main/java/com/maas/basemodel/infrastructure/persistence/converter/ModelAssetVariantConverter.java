package com.maas.basemodel.infrastructure.persistence.converter;

import com.maas.common.core.enums.WireEnums;

import com.maas.basemodel.domain.entity.ModelAssetVariant;
import com.maas.basemodel.domain.vo.AssetVariantStatus;
import com.maas.basemodel.infrastructure.persistence.po.ModelAssetVariantPO;

/** 变体资产转换。 */
public final class ModelAssetVariantConverter {

    private ModelAssetVariantConverter() {
    }

    /** PO → 领域。 */
    public static ModelAssetVariant toDomain(ModelAssetVariantPO po) {
        if (po == null) {
            return null;
        }
        ModelAssetVariant v = new ModelAssetVariant();
        v.setId(po.getId());
        v.setBaseModelId(po.getBaseModelId());
        v.setRevision(po.getRevision());
        v.setVariant(po.getVariant());
        v.setStoragePrefix(po.getStoragePrefix());
        v.setEntryPath(po.getEntryPath());
        v.setEntryDigest(po.getEntryDigest());
        v.setStatus(po.getStatus() == null ? null : WireEnums.safe(() -> AssetVariantStatus.fromWire(po.getStatus())));
        v.setDisposition(po.getDisposition());
        v.setRole(po.getRole() == null ? "model" : po.getRole());
        v.setRetryCount(po.getRetryCount());
        v.setArchitectureJson(po.getArchitectureJson());
        v.setQuantizationJson(po.getQuantizationJson());
        v.setLicenseJson(po.getLicenseJson());
        v.setProvenanceJson(po.getProvenanceJson());
        v.setCompatibilityJson(po.getCompatibilityJson());
        v.setSecurityJson(po.getSecurityJson());
        v.setChecksJson(po.getChecksJson());
        v.setErrorJson(po.getErrorJson());
        v.setReasonJson(po.getReasonJson());
        v.setReportUri(po.getReportUri());
        v.setSizeBytes(po.getSizeBytes());
        v.setErrorMessage(po.getErrorMessage());
        v.setAckedAt(po.getAckedAt());
        v.setAckedBy(po.getAckedBy());
        v.setAckNote(po.getAckNote());
        v.setStartedAt(po.getStartedAt());
        v.setFinishedAt(po.getFinishedAt());
        v.setCreatedAt(po.getCreatedAt());
        v.setUpdatedAt(po.getUpdatedAt());
        v.setVersion(po.getVersion());
        return v;
    }

    /** 领域 → PO。 */
    public static ModelAssetVariantPO toPO(ModelAssetVariant v) {
        ModelAssetVariantPO po = new ModelAssetVariantPO();
        po.setId(v.getId());
        po.setBaseModelId(v.getBaseModelId());
        po.setRevision(v.getRevision());
        po.setVariant(v.getVariant());
        po.setStoragePrefix(v.getStoragePrefix());
        po.setEntryPath(v.getEntryPath());
        po.setEntryDigest(v.getEntryDigest());
        po.setStatus(v.getStatus() == null ? null : v.getStatus().wire());
        po.setDisposition(v.getDisposition());
        po.setRole(v.getRole());
        po.setRetryCount(v.getRetryCount() == null ? 0 : v.getRetryCount());
        po.setArchitectureJson(v.getArchitectureJson());
        po.setQuantizationJson(v.getQuantizationJson());
        po.setLicenseJson(v.getLicenseJson());
        po.setProvenanceJson(v.getProvenanceJson());
        po.setCompatibilityJson(v.getCompatibilityJson());
        po.setSecurityJson(v.getSecurityJson());
        po.setChecksJson(v.getChecksJson());
        po.setErrorJson(v.getErrorJson());
        po.setReasonJson(v.getReasonJson());
        po.setReportUri(v.getReportUri());
        po.setSizeBytes(v.getSizeBytes());
        po.setErrorMessage(v.getErrorMessage());
        po.setAckedAt(v.getAckedAt());
        po.setAckedBy(v.getAckedBy());
        po.setAckNote(v.getAckNote());
        po.setStartedAt(v.getStartedAt());
        po.setFinishedAt(v.getFinishedAt());
        return po;
    }
}
