/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.infrastructure.persistence.converter;

import com.maas.common.core.enums.WireEnums;

import com.maas.dataset.domain.entity.DatasetScanTask;
import com.maas.dataset.domain.vo.DatasetScanStatus;
import com.maas.dataset.infrastructure.persistence.po.DatasetScanTaskPO;

/** 数据集收尾扫描任务转换。 */
public final class DatasetScanTaskConverter {

    private DatasetScanTaskConverter() {
    }

    /** PO → 领域。 */
    public static DatasetScanTask toDomain(DatasetScanTaskPO po) {
        if (po == null) {
            return null;
        }
        DatasetScanTask t = new DatasetScanTask();
        t.setId(po.getId());
        t.setDatasetId(po.getDatasetId());
        t.setDatasetVersion(po.getDatasetVersion());
        t.setStoragePrefix(po.getStoragePrefix());
        t.setStatus(po.getStatus() == null ? null : WireEnums.safe(() -> DatasetScanStatus.fromWire(po.getStatus())));
        t.setProgress(po.getProgress());
        t.setRetryCount(po.getRetryCount());
        t.setErrorMessage(po.getErrorMessage());
        t.setSummaryJson(po.getSummaryJson());
        t.setStartedAt(po.getStartedAt());
        t.setFinishedAt(po.getFinishedAt());
        t.setCreatedAt(po.getCreatedAt());
        t.setUpdatedAt(po.getUpdatedAt());
        t.setVersion(po.getVersion());
        return t;
    }

    /** 领域 → PO。 */
    public static DatasetScanTaskPO toPO(DatasetScanTask t) {
        DatasetScanTaskPO po = new DatasetScanTaskPO();
        po.setId(t.getId());
        po.setDatasetId(t.getDatasetId());
        po.setDatasetVersion(t.getDatasetVersion());
        po.setStoragePrefix(t.getStoragePrefix());
        po.setStatus(t.getStatus() == null ? null : t.getStatus().wire());
        po.setProgress(t.getProgress() == null ? 0 : t.getProgress());
        po.setRetryCount(t.getRetryCount() == null ? 0 : t.getRetryCount());
        po.setErrorMessage(t.getErrorMessage());
        po.setSummaryJson(t.getSummaryJson());
        po.setStartedAt(t.getStartedAt());
        po.setFinishedAt(t.getFinishedAt());
        return po;
    }
}
