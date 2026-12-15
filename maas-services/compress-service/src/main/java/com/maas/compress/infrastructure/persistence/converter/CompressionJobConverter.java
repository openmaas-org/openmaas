/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.infrastructure.persistence.converter;

import com.maas.common.core.enums.WireEnums;

import com.maas.compress.domain.entity.CompressionJob;
import com.maas.compress.domain.vo.CompressMethod;
import com.maas.compress.domain.vo.CompressStatus;
import com.maas.compress.domain.vo.TargetQuant;
import com.maas.compress.infrastructure.persistence.po.CompressionJobPO;

/** 压缩任务转换。 */
public final class CompressionJobConverter {
    private CompressionJobConverter() {
    }

    public static CompressionJob toDomain(CompressionJobPO po) {
        if (po == null) {
            return null;
        }
        CompressionJob job = new CompressionJob();
        job.setId(po.getId());
        job.setName(po.getName());
        job.setSourceModelId(po.getSourceModelId());
        job.setSourceArtifactId(po.getSourceArtifactId());
        job.setMethod(po.getMethod() == null ? null : WireEnums.safe(() -> CompressMethod.fromWire(po.getMethod())));
        job.setTargetQuant(po.getTargetQuant() == null ? null : WireEnums.safe(() -> TargetQuant.fromWire(po.getTargetQuant())));
        job.setCalibrationDatasetId(po.getCalibrationDatasetId());
        job.setConfigJson(po.getConfigJson());
        job.setResourceSpecJson(po.getResourceSpecJson());
        job.setEngineJobId(po.getEngineJobId());
        job.setOutputArtifactId(po.getOutputArtifactId());
        job.setPlanId(po.getPlanId());
        job.setPlanRunId(po.getPlanRunId());
        job.setPlanStepRunId(po.getPlanStepRunId());
        job.setProgress(po.getProgress());
        job.setStatus(po.getStatus() == null ? null : WireEnums.safe(() -> CompressStatus.fromWire(po.getStatus())));
        job.setErrorMessage(po.getErrorMessage());
        job.setStartedAt(po.getStartedAt());
        job.setFinishedAt(po.getFinishedAt());
        job.setCreatedAt(po.getCreatedAt());
        job.setUpdatedAt(po.getUpdatedAt());
        return job;
    }

    public static CompressionJobPO toPO(CompressionJob job) {
        CompressionJobPO po = new CompressionJobPO();
        po.setId(job.getId());
        po.setName(job.getName());
        po.setSourceModelId(job.getSourceModelId());
        po.setSourceArtifactId(job.getSourceArtifactId());
        po.setMethod(job.getMethod() == null ? null : job.getMethod().wire());
        po.setTargetQuant(job.getTargetQuant() == null ? null : job.getTargetQuant().wire());
        po.setCalibrationDatasetId(job.getCalibrationDatasetId());
        po.setConfigJson(job.getConfigJson());
        po.setResourceSpecJson(job.getResourceSpecJson());
        po.setEngineJobId(job.getEngineJobId());
        po.setOutputArtifactId(job.getOutputArtifactId());
        po.setPlanId(job.getPlanId());
        po.setPlanRunId(job.getPlanRunId());
        po.setPlanStepRunId(job.getPlanStepRunId());
        po.setProgress(job.getProgress());
        po.setStatus(job.getStatus() == null ? null : job.getStatus().wire());
        po.setErrorMessage(job.getErrorMessage());
        po.setStartedAt(job.getStartedAt());
        po.setFinishedAt(job.getFinishedAt());
        return po;
    }
}
