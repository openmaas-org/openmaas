/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web;

import com.maas.dataset.adapter.web.dto.DatasetImportTaskResponse;
import com.maas.dataset.domain.entity.DatasetImportTask;

/** 导入任务 Web 装配器。 */
public final class DatasetImportWebAssembler {

    private DatasetImportWebAssembler() {
    }

    /** 任务 → 响应。 */
    public static DatasetImportTaskResponse toResponse(DatasetImportTask t) {
        return new DatasetImportTaskResponse(
                t.getId(), t.getDatasetId(), t.getSource(), t.getRepoId(), t.getRevision(),
                t.getStatus() == null ? null : t.getStatus().wire(), t.getProgress(),
                t.getDownloadedBytes(), t.getTotalBytes(), t.getReusedBytes(), t.getCompletedFiles(), t.getTotalFiles(),
                t.getOutputUri(), t.getErrorMessage(), t.getStartedAt(), t.getFinishedAt(), t.getCreatedAt());
    }
}
