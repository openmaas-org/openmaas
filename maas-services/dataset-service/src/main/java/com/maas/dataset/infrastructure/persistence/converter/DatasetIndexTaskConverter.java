/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.infrastructure.persistence.converter;

import com.maas.common.core.enums.WireEnums;

import com.maas.dataset.domain.entity.DatasetIndexTask;
import com.maas.dataset.domain.vo.DatasetIndexStatus;
import com.maas.dataset.infrastructure.persistence.po.DatasetIndexTaskPO;

/** 数据集检索索引任务转换。 */
public final class DatasetIndexTaskConverter {
    private DatasetIndexTaskConverter() {}

    /** PO → 领域。 */
    public static DatasetIndexTask toDomain(DatasetIndexTaskPO po) {
        if (po == null) { return null; }
        DatasetIndexTask t = new DatasetIndexTask();
        t.setId(po.getId());
        t.setDatasetId(po.getDatasetId());
        t.setSourceVersion(po.getSourceVersion());
        t.setOutputPrefix(po.getOutputPrefix());
        t.setKind(po.getKind());
        t.setStatus(po.getStatus() == null ? null : WireEnums.safe(() -> DatasetIndexStatus.fromWire(po.getStatus())));
        t.setProgress(po.getProgress());
        t.setRetryCount(po.getRetryCount());
        t.setErrorMessage(po.getErrorMessage());
        t.setReportJson(po.getReportJson());
        t.setIndexUri(po.getIndexUri());
        t.setStartedAt(po.getStartedAt());
        t.setFinishedAt(po.getFinishedAt());
        t.setCreatedAt(po.getCreatedAt());
        t.setUpdatedAt(po.getUpdatedAt());
        t.setVersion(po.getVersion());
        return t;
    }

    /** 领域 → PO。 */
    public static DatasetIndexTaskPO toPO(DatasetIndexTask t) {
        DatasetIndexTaskPO po = new DatasetIndexTaskPO();
        po.setId(t.getId());
        po.setDatasetId(t.getDatasetId());
        po.setSourceVersion(t.getSourceVersion());
        po.setOutputPrefix(t.getOutputPrefix());
        po.setKind(t.getKind());
        po.setStatus(t.getStatus() == null ? null : t.getStatus().wire());
        po.setProgress(t.getProgress() == null ? 0 : t.getProgress());
        po.setRetryCount(t.getRetryCount() == null ? 0 : t.getRetryCount());
        po.setErrorMessage(t.getErrorMessage());
        po.setReportJson(t.getReportJson());
        po.setIndexUri(t.getIndexUri());
        po.setStartedAt(t.getStartedAt());
        po.setFinishedAt(t.getFinishedAt());
        return po;
    }
}
