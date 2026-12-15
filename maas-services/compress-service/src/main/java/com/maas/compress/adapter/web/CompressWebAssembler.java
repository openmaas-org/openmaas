/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.web;

import com.maas.compress.adapter.web.dto.CompressJobResponse;
import com.maas.compress.domain.entity.CompressionJob;

/** Web 装配器。 */
public final class CompressWebAssembler {
    private CompressWebAssembler() {
    }

    /** 任务 → 响应。 */
    public static CompressJobResponse toResponse(CompressionJob job, long tenantId) {
        return new CompressJobResponse(job.getId(), tenantId, job.getName(), job.getSourceModelId(),
                job.getSourceArtifactId(),
                job.getMethod() == null ? null : job.getMethod().wire(),
                job.getTargetQuant() == null ? null : job.getTargetQuant().wire(),
                job.getCalibrationDatasetId(), job.getConfigJson(), job.getOutputArtifactId(),
                job.getPlanId(), job.getPlanRunId(), job.getPlanStepRunId(), job.getProgress(),
                job.getStatus() == null ? null : job.getStatus().wire(),
                job.getErrorMessage(), job.getCreatedAt());
    }
}
