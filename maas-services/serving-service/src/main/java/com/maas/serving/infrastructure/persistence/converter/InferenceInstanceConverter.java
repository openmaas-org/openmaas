/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.converter;

import com.maas.common.core.enums.WireEnums;

import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.vo.Engine;
import com.maas.serving.domain.vo.InstanceStatus;
import com.maas.serving.infrastructure.persistence.po.InferenceInstancePO;

/**
 * 推理实例领域对象与持久化对象互转。
 *
 * <p>分层：infrastructure。</p>
 */
public final class InferenceInstanceConverter {

    private InferenceInstanceConverter() {
    }

    /** PO → 领域对象。 */
    public static InferenceInstance toDomain(InferenceInstancePO po) {
        if (po == null) {
            return null;
        }
        InferenceInstance instance = new InferenceInstance();
        instance.setId(po.getId());
        instance.setName(po.getName());
        instance.setArtifactId(po.getArtifactId());
        instance.setBaseModelId(po.getBaseModelId());
        instance.setEngine(po.getEngine() == null ? null : WireEnums.safe(() -> Engine.fromWire(po.getEngine())));
        instance.setEngineVersion(po.getEngineVersion());
        instance.setDeploymentType(po.getDeploymentType());
        instance.setEndpointUrl(po.getEndpointUrl());
        instance.setApiKeyHash(po.getApiKeyHash());
        instance.setApiKeyPrefix(po.getApiKeyPrefix());
        instance.setApiKeyCreatedAt(po.getApiKeyCreatedAt());
        instance.setApiKeyRevokedAt(po.getApiKeyRevokedAt());
        instance.setAuthMode(po.getAuthMode());
        instance.setAuthDisabledUntil(po.getAuthDisabledUntil());
        instance.setOpenaiCompatible(po.getOpenaiCompatible());
        instance.setReplicas(po.getReplicas());
        instance.setGpuType(po.getGpuType());
        instance.setGpuCount(po.getGpuCount());
        instance.setNodeName(po.getNodeName());
        instance.setResourceSpecJson(po.getResourceSpecJson());
        instance.setConfigJson(po.getConfigJson());
        instance.setHealthStatus(po.getHealthStatus());
        instance.setLastHealthAt(po.getLastHealthAt());
        instance.setMetricsJson(po.getMetricsJson());
        instance.setStatus(po.getStatus() == null ? null : WireEnums.safe(() -> InstanceStatus.fromWire(po.getStatus())));
        instance.setErrorMessage(po.getErrorMessage());
        instance.setStartedAt(po.getStartedAt());
        instance.setStoppedAt(po.getStoppedAt());
        instance.setPrecision(po.getPrecision());
        instance.setDevice(po.getDevice());
        instance.setMaxLoras(po.getMaxLoras());
        instance.setMaxLoraRank(po.getMaxLoraRank());
        instance.setLoraName(po.getLoraName());
        instance.setCreatedAt(po.getCreatedAt());
        instance.setUpdatedAt(po.getUpdatedAt());
        return instance;
    }

    /** 领域对象 → PO（不填充审计时间）。 */
    public static InferenceInstancePO toPO(InferenceInstance instance) {
        InferenceInstancePO po = new InferenceInstancePO();
        po.setId(instance.getId());
        po.setName(instance.getName());
        po.setArtifactId(instance.getArtifactId());
        po.setBaseModelId(instance.getBaseModelId());
        po.setEngine(instance.getEngine() == null ? null : instance.getEngine().wire());
        po.setEngineVersion(instance.getEngineVersion());
        po.setDeploymentType(instance.getDeploymentType());
        po.setEndpointUrl(instance.getEndpointUrl());
        po.setApiKeyHash(instance.getApiKeyHash());
        po.setApiKeyPrefix(instance.getApiKeyPrefix());
        po.setApiKeyCreatedAt(instance.getApiKeyCreatedAt());
        po.setApiKeyRevokedAt(instance.getApiKeyRevokedAt());
        po.setAuthMode(instance.getAuthMode());
        po.setAuthDisabledUntil(instance.getAuthDisabledUntil());
        po.setOpenaiCompatible(instance.getOpenaiCompatible());
        po.setReplicas(instance.getReplicas());
        po.setGpuType(instance.getGpuType());
        po.setGpuCount(instance.getGpuCount());
        po.setNodeName(instance.getNodeName());
        po.setResourceSpecJson(instance.getResourceSpecJson());
        po.setConfigJson(instance.getConfigJson());
        po.setHealthStatus(instance.getHealthStatus());
        po.setLastHealthAt(instance.getLastHealthAt());
        po.setMetricsJson(instance.getMetricsJson());
        po.setStatus(instance.getStatus() == null ? null : instance.getStatus().wire());
        po.setErrorMessage(instance.getErrorMessage());
        po.setStartedAt(instance.getStartedAt());
        po.setStoppedAt(instance.getStoppedAt());
        po.setPrecision(instance.getPrecision());
        po.setDevice(instance.getDevice());
        po.setMaxLoras(instance.getMaxLoras());
        po.setMaxLoraRank(instance.getMaxLoraRank());
        po.setLoraName(instance.getLoraName());
        return po;
    }
}
