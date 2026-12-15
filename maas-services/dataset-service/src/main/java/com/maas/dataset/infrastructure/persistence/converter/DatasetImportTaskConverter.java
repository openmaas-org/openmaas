/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.infrastructure.persistence.converter;

import com.maas.common.core.enums.WireEnums;

import com.maas.dataset.domain.entity.DatasetImportTask;
import com.maas.dataset.domain.vo.ImportStatus;
import com.maas.dataset.infrastructure.persistence.po.DatasetImportTaskPO;

/** 数据集导入任务转换。 */
public final class DatasetImportTaskConverter {

    private DatasetImportTaskConverter() {
    }

    /** PO → 领域。 */
    public static DatasetImportTask toDomain(DatasetImportTaskPO po) {
        if (po == null) {
            return null;
        }
        DatasetImportTask t = new DatasetImportTask();
        t.setId(po.getId());
        t.setDatasetId(po.getDatasetId());
        t.setSource(po.getSource());
        t.setRepoId(po.getRepoId());
        t.setRevision(po.getRevision());
        t.setFilesJson(po.getFilesJson());
        t.setStatus(po.getStatus() == null ? null : WireEnums.safe(() -> ImportStatus.fromWire(po.getStatus())));
        t.setProgress(po.getProgress());
        t.setDownloadedBytes(po.getDownloadedBytes());
        t.setTotalBytes(po.getTotalBytes());
        t.setReusedBytes(po.getReusedBytes());
        t.setCompletedFiles(po.getCompletedFiles());
        t.setTotalFiles(po.getTotalFiles());
        t.setOutputUri(po.getOutputUri());
        t.setErrorMessage(po.getErrorMessage());
        t.setStartedAt(po.getStartedAt());
        t.setFinishedAt(po.getFinishedAt());
        t.setCreatedAt(po.getCreatedAt());
        t.setUpdatedAt(po.getUpdatedAt());
        t.setVersion(po.getVersion());
        t.setRetryCount(po.getRetryCount());
        return t;
    }

    /** 领域 → PO。 */
    public static DatasetImportTaskPO toPO(DatasetImportTask t) {
        DatasetImportTaskPO po = new DatasetImportTaskPO();
        po.setId(t.getId());
        po.setDatasetId(t.getDatasetId());
        po.setSource(t.getSource());
        po.setRepoId(t.getRepoId());
        po.setRevision(t.getRevision());
        po.setFilesJson(t.getFilesJson());
        po.setStatus(t.getStatus() == null ? null : t.getStatus().wire());
        po.setProgress(t.getProgress());
        po.setDownloadedBytes(t.getDownloadedBytes());
        po.setTotalBytes(t.getTotalBytes());
        po.setReusedBytes(t.getReusedBytes());
        po.setCompletedFiles(t.getCompletedFiles());
        po.setTotalFiles(t.getTotalFiles());
        po.setOutputUri(t.getOutputUri());
        po.setErrorMessage(t.getErrorMessage());
        po.setStartedAt(t.getStartedAt());
        po.setFinishedAt(t.getFinishedAt());
        po.setRetryCount(t.getRetryCount() == null ? 0 : t.getRetryCount());
        return po;
    }
}
