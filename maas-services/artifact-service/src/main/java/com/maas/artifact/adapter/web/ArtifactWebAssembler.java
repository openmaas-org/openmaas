/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.adapter.web;

import com.maas.artifact.adapter.web.dto.ArtifactResponse;
import com.maas.artifact.app.support.ModelCardSupport;
import com.maas.artifact.domain.entity.ModelArtifact;

/**
 * Web 层装配器：领域对象 → 响应 DTO。
 *
 * <p>分层：adapter/web。</p>
 */
public final class ArtifactWebAssembler {

    private ArtifactWebAssembler() {
    }

    /**
     * 制品 → 响应。
     *
     * @param artifact 制品
     * @param tenantId 当前请求租户 ID
     * @return 响应 DTO
     */
    public static ArtifactResponse toResponse(ModelArtifact artifact, long tenantId) {
        java.util.List<String> releaseBlockers = ModelCardSupport.releaseBlockers(
                artifact.getEvalSummaryJson(), artifact.getModelCardJson());
        return new ArtifactResponse(
                artifact.getId(), tenantId, artifact.getName(),
                artifact.getArtifactType() == null ? null : artifact.getArtifactType().wire(),
                artifact.getSourceType(), artifact.getSourceJobId(), artifact.getBaseModelId(),
                artifact.getParentArtifactId(), artifact.getStorageUri(), artifact.getFormat(),
                artifact.getSizeBytes(), artifact.getChecksum(), artifact.getSourceHash(),
                artifact.getStage() == null ? null : artifact.getStage().wire(),
                artifact.getEvalSummaryJson(), artifact.getMetricsJson(),
                artifact.getMode(), artifact.getPrecision(), artifact.getFilesJson(),
                artifact.getStatus() == null ? null : artifact.getStatus().wire(),
                artifact.getDescription(), artifact.getModelCardJson(),
                ModelCardSupport.modelCardBlockers(artifact.getModelCardJson()).isEmpty(),
                releaseBlockers.isEmpty(), releaseBlockers,
                artifact.getCreatedAt(), artifact.getUpdatedAt());
    }
}
