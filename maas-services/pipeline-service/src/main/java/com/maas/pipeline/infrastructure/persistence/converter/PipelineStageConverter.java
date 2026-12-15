/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.persistence.converter;

import com.maas.pipeline.domain.entity.PipelineStage;
import com.maas.pipeline.domain.vo.PipelineStageKey;
import com.maas.pipeline.domain.vo.PipelineStageStatus;
import com.maas.pipeline.infrastructure.persistence.po.PipelineStagePO;

import java.time.OffsetDateTime;

/**
 * 流水线阶段转换器。
 *
 * <p>分层：infrastructure。</p>
 */
public final class PipelineStageConverter {

    private PipelineStageConverter() {
    }

    /** 转 PO。 */
    public static PipelineStagePO toPO(PipelineStage source) {
        PipelineStagePO po = new PipelineStagePO();
        po.setId(source.getId());
        po.setTenantId(source.getTenantId());
        po.setRunId(source.getRunId());
        po.setStageKey(source.getStageKey() == null ? null : source.getStageKey().wire());
        po.setStageOrder(source.getStageOrder());
        po.setStatus(source.getStatus() == null ? null : source.getStatus().wire());
        po.setReused(source.isReused());
        po.setSourceType(source.getSourceType());
        po.setSourceId(source.getSourceId());
        po.setAttempt(source.getAttempt());
        po.setNodeId(source.getNodeId());
        po.setConfigJson(source.getConfigJson());
        po.setMetricsJson(source.getMetricsJson());
        po.setStartedAt(source.getStartedAt());
        po.setFinishedAt(source.getFinishedAt());
        po.setErrorCode(source.getErrorCode());
        po.setErrorMessage(source.getErrorMessage());
        po.setCreatedAt(source.getCreatedAt());
        po.setUpdatedAt(OffsetDateTime.now());
        return po;
    }

    /** 转领域。 */
    public static PipelineStage toDomain(PipelineStagePO po) {
        if (po == null) {
            return null;
        }
        PipelineStage target = new PipelineStage();
        target.setId(po.getId());
        target.setTenantId(po.getTenantId());
        target.setRunId(po.getRunId());
        target.setStageKey(po.getStageKey() == null ? null : PipelineStageKey.fromWire(po.getStageKey()));
        target.setStageOrder(po.getStageOrder() == null ? 0 : po.getStageOrder());
        target.setStatus(po.getStatus() == null ? null : PipelineStageStatus.fromWire(po.getStatus()));
        target.setReused(Boolean.TRUE.equals(po.getReused()));
        target.setSourceType(po.getSourceType());
        target.setSourceId(po.getSourceId());
        target.setAttempt(po.getAttempt() == null ? 0 : po.getAttempt());
        target.setNodeId(po.getNodeId());
        target.setConfigJson(po.getConfigJson());
        target.setMetricsJson(po.getMetricsJson());
        target.setStartedAt(po.getStartedAt());
        target.setFinishedAt(po.getFinishedAt());
        target.setErrorCode(po.getErrorCode());
        target.setErrorMessage(po.getErrorMessage());
        target.setCreatedAt(po.getCreatedAt());
        target.setUpdatedAt(po.getUpdatedAt());
        return target;
    }
}
