/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web;

import com.maas.serving.adapter.web.dto.InferenceResponse;
import com.maas.serving.app.support.ErrorMessageSanitizer;
import com.maas.serving.domain.entity.InferenceInstance;

/**
 * Web 层装配器：领域对象 → 响应 DTO。
 *
 * <p>分层：adapter/web。</p>
 */
public final class InferenceWebAssembler {

    private InferenceWebAssembler() {
    }

    /**
     * 实例 → 响应。
     *
     * @param instance 实例
     * @param tenantId 租户 ID
     * @return 响应 DTO
     */
    public static InferenceResponse toResponse(InferenceInstance instance, long tenantId) {
        return toResponse(instance, tenantId, null);
    }

    /** 实例 → 响应（可附带一次性明文 Key）。 */
    public static InferenceResponse toResponse(InferenceInstance instance, long tenantId, String apiKeyOnce) {
        return toResponse(instance, tenantId, apiKeyOnce, null);
    }

    /** 实例 → 响应（附带内部地址、公共入口地址与一次性明文 Key）。 */
    public static InferenceResponse toResponse(InferenceInstance instance, long tenantId,
                                               String apiKeyOnce, String publicEndpointUrl) {
        return new InferenceResponse(
                instance.getId(), tenantId, instance.getName(), instance.getArtifactId(),
                instance.getBaseModelId(),
                instance.getEngine() == null ? null : instance.getEngine().wire(),
                instance.getPrecision(), instance.getDevice(),
                instance.getMaxLoras(), instance.getMaxLoraRank(), instance.getLoraName(),
                instance.getDeploymentType(), instance.getEndpointUrl(), publicEndpointUrl,
                instance.getApiKeyPrefix(), instance.getApiKeyCreatedAt(), instance.getApiKeyRevokedAt(),
                instance.getAuthMode(), instance.getAuthDisabledUntil(),
                apiKeyOnce, instance.getOpenaiCompatible(),
                instance.getReplicas(), instance.getGpuType(), instance.getGpuCount(),
                instance.getNodeName(), instance.getConfigJson(),
                instance.getHealthStatus(), instance.getLastHealthAt(),
                instance.getStatus() == null ? null : instance.getStatus().wire(),
                instance.getErrorMessage() == null ? null
                        : ErrorMessageSanitizer.sanitize(instance.getErrorMessage(), 2000),
                instance.getStartedAt(), instance.getStoppedAt(),
                instance.getCreatedAt(), instance.getUpdatedAt());
    }
}
