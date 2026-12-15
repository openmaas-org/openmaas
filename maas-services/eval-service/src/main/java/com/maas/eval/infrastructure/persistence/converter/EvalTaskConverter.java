/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.infrastructure.persistence.converter;

import com.maas.common.core.enums.WireEnums;

import com.maas.eval.domain.entity.EvalTask;
import com.maas.eval.domain.vo.EvalStatus;
import com.maas.eval.domain.vo.EvalType;
import com.maas.eval.infrastructure.persistence.po.EvalTaskPO;

/** 评测任务转换。 */
public final class EvalTaskConverter {
    private EvalTaskConverter() {
    }

    public static EvalTask toDomain(EvalTaskPO po) {
        if (po == null) {
            return null;
        }
        EvalTask task = new EvalTask();
        task.setId(po.getId());
        task.setName(po.getName());
        task.setArtifactId(po.getArtifactId());
        task.setInferenceInstanceId(po.getInferenceInstanceId());
        task.setEvalSetId(po.getEvalSetId());
        task.setEvalType(po.getEvalType() == null ? null : WireEnums.safe(() -> EvalType.fromWire(po.getEvalType())));
        task.setMetricsConfigJson(po.getMetricsConfigJson());
        task.setMetricsResultJson(po.getMetricsResultJson());
        task.setScore(po.getScore());
        task.setGatePassed(po.getGatePassed());
        task.setResultUri(po.getResultUri());
        task.setEngineJobId(po.getEngineJobId());
        task.setStatus(po.getStatus() == null ? null : WireEnums.safe(() -> EvalStatus.fromWire(po.getStatus())));
        task.setErrorMessage(po.getErrorMessage());
        task.setStartedAt(po.getStartedAt());
        task.setFinishedAt(po.getFinishedAt());
        task.setCreatedAt(po.getCreatedAt());
        task.setUpdatedAt(po.getUpdatedAt());
        return task;
    }

    public static EvalTaskPO toPO(EvalTask task) {
        EvalTaskPO po = new EvalTaskPO();
        po.setId(task.getId());
        po.setName(task.getName());
        po.setArtifactId(task.getArtifactId());
        po.setInferenceInstanceId(task.getInferenceInstanceId());
        po.setEvalSetId(task.getEvalSetId());
        po.setEvalType(task.getEvalType() == null ? null : task.getEvalType().wire());
        po.setMetricsConfigJson(task.getMetricsConfigJson());
        po.setMetricsResultJson(task.getMetricsResultJson());
        po.setScore(task.getScore());
        po.setGatePassed(task.getGatePassed());
        po.setResultUri(task.getResultUri());
        po.setEngineJobId(task.getEngineJobId());
        po.setStatus(task.getStatus() == null ? null : task.getStatus().wire());
        po.setErrorMessage(task.getErrorMessage());
        po.setStartedAt(task.getStartedAt());
        po.setFinishedAt(task.getFinishedAt());
        return po;
    }
}
