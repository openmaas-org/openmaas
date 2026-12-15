/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.infrastructure.persistence.converter;

import com.maas.common.core.enums.WireEnums;

import com.maas.dataset.domain.entity.DatasetTransformTask;
import com.maas.dataset.domain.vo.DatasetTransformStatus;
import com.maas.dataset.infrastructure.persistence.po.DatasetTransformTaskPO;

/** 数据集派生处理任务转换。 */
public final class DatasetTransformTaskConverter {

    private DatasetTransformTaskConverter() {
    }

    /** PO → 领域。 */
    public static DatasetTransformTask toDomain(DatasetTransformTaskPO po) {
        if (po == null) {
            return null;
        }
        DatasetTransformTask t = new DatasetTransformTask();
        t.setId(po.getId());
        t.setDatasetId(po.getDatasetId());
        t.setSourceVersion(po.getSourceVersion());
        t.setOutputPrefix(po.getOutputPrefix());
        t.setOpsJson(po.getOpsJson());
        t.setStatus(po.getStatus() == null ? null : WireEnums.safe(() -> DatasetTransformStatus.fromWire(po.getStatus())));
        t.setProgress(po.getProgress());
        t.setRetryCount(po.getRetryCount());
        t.setErrorMessage(po.getErrorMessage());
        t.setReportJson(po.getReportJson());
        t.setDerivedDatasetId(po.getDerivedDatasetId());
        t.setStartedAt(po.getStartedAt());
        t.setFinishedAt(po.getFinishedAt());
        t.setCreatedAt(po.getCreatedAt());
        t.setUpdatedAt(po.getUpdatedAt());
        t.setVersion(po.getVersion());
        return t;
    }

    /** 领域 → PO。 */
    public static DatasetTransformTaskPO toPO(DatasetTransformTask t) {
        DatasetTransformTaskPO po = new DatasetTransformTaskPO();
        po.setId(t.getId());
        po.setDatasetId(t.getDatasetId());
        po.setSourceVersion(t.getSourceVersion());
        po.setOutputPrefix(t.getOutputPrefix());
        po.setOpsJson(t.getOpsJson());
        po.setStatus(t.getStatus() == null ? null : t.getStatus().wire());
        po.setProgress(t.getProgress() == null ? 0 : t.getProgress());
        po.setRetryCount(t.getRetryCount() == null ? 0 : t.getRetryCount());
        po.setErrorMessage(t.getErrorMessage());
        po.setReportJson(t.getReportJson());
        po.setDerivedDatasetId(t.getDerivedDatasetId());
        po.setStartedAt(t.getStartedAt());
        po.setFinishedAt(t.getFinishedAt());
        return po;
    }
}
