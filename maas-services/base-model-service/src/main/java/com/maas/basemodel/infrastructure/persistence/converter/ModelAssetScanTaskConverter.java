package com.maas.basemodel.infrastructure.persistence.converter;

import com.maas.common.core.enums.WireEnums;

import com.maas.basemodel.domain.entity.ModelAssetScanTask;
import com.maas.basemodel.domain.vo.AssetScanStatus;
import com.maas.basemodel.infrastructure.persistence.po.ModelAssetScanTaskPO;

/** 扫描任务转换。 */
public final class ModelAssetScanTaskConverter {

    private ModelAssetScanTaskConverter() {
    }

    /** PO → 领域。 */
    public static ModelAssetScanTask toDomain(ModelAssetScanTaskPO po) {
        if (po == null) {
            return null;
        }
        ModelAssetScanTask t = new ModelAssetScanTask();
        t.setId(po.getId());
        t.setBaseModelId(po.getBaseModelId());
        t.setRevision(po.getRevision());
        t.setStoragePrefix(po.getStoragePrefix());
        t.setStatus(po.getStatus() == null ? null : WireEnums.safe(() -> AssetScanStatus.fromWire(po.getStatus())));
        t.setProgress(po.getProgress());
        t.setRetryCount(po.getRetryCount());
        t.setErrorMessage(po.getErrorMessage());
        t.setSummaryJson(po.getSummaryJson());
        t.setReportUri(po.getReportUri());
        t.setStartedAt(po.getStartedAt());
        t.setFinishedAt(po.getFinishedAt());
        t.setCreatedAt(po.getCreatedAt());
        t.setUpdatedAt(po.getUpdatedAt());
        t.setVersion(po.getVersion());
        return t;
    }

    /** 领域 → PO。 */
    public static ModelAssetScanTaskPO toPO(ModelAssetScanTask t) {
        ModelAssetScanTaskPO po = new ModelAssetScanTaskPO();
        po.setId(t.getId());
        po.setBaseModelId(t.getBaseModelId());
        po.setRevision(t.getRevision());
        po.setStoragePrefix(t.getStoragePrefix());
        po.setStatus(t.getStatus() == null ? null : t.getStatus().wire());
        po.setProgress(t.getProgress());
        po.setRetryCount(t.getRetryCount() == null ? 0 : t.getRetryCount());
        po.setErrorMessage(t.getErrorMessage());
        po.setSummaryJson(t.getSummaryJson());
        po.setReportUri(t.getReportUri());
        po.setStartedAt(t.getStartedAt());
        po.setFinishedAt(t.getFinishedAt());
        return po;
    }
}
