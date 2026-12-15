/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.entity;

import com.maas.serving.domain.vo.Engine;
import com.maas.serving.domain.vo.InstanceStatus;

import java.time.OffsetDateTime;

/**
 * 推理实例聚合根。
 *
 * <p>分层：domain。承载实例元信息与部署状态流转。</p>
 */
public class InferenceInstance {

    private Long id;
    private String name;
    private Long artifactId;
    private Long baseModelId;
    private Engine engine;
    private String engineVersion;
    private String deploymentType;
    private String endpointUrl;
    private String apiKeyHash;
    private String apiKeyPrefix;
    private OffsetDateTime apiKeyCreatedAt;
    private OffsetDateTime apiKeyRevokedAt;
    /** 鉴权模式：api_key/none。 */
    private String authMode;
    /** 临时免密到期时间。 */
    private OffsetDateTime authDisabledUntil;
    private Boolean openaiCompatible;
    private Integer replicas;
    private String gpuType;
    private Integer gpuCount;
    private String nodeName;
    private String resourceSpecJson;
    private String configJson;
    private String healthStatus;
    private OffsetDateTime lastHealthAt;
    private String metricsJson;
    private InstanceStatus status;
    private String errorMessage;
    private OffsetDateTime startedAt;
    private OffsetDateTime stoppedAt;

    /** 推理精度：bf16/fp16/fp32，可空。 */
    private String precision;

    /** 设备：auto/rocm/cuda/cpu/dry-run，可空。 */
    private String device;

    /** vLLM 最大并发 LoRA 数。 */
    private Integer maxLoras;

    /** vLLM 最大 LoRA rank。 */
    private Integer maxLoraRank;

    /** 平台内 LoRA 名称（请求 model 字段）。 */
    private String loraName;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    /** 进入部署中。 */
    public void markDeploying() {
        this.status = InstanceStatus.DEPLOYING;
    }

    /** 重新进入创建态（start/换 LoRA 重启）；清空失败原因。 */
    public void markCreating() {
        this.status = InstanceStatus.CREATING;
        this.errorMessage = null;
    }

    /**
     * 切换 LoRA 适配器（重启加载）。
     *
     * @param artifactId 制品 ID，可空=卸载
     * @param loraName   LoRA 名称，可空
     */
    public void assignLora(Long artifactId, String loraName) {
        this.artifactId = artifactId;
        this.loraName = loraName;
        markCreating();
    }

    /**
     * 部署成功进入运行中。
     *
     * @param endpointUrl 推理地址
     */
    public void markRunning(String endpointUrl) {
        this.status = InstanceStatus.RUNNING;
        this.endpointUrl = endpointUrl;
        this.errorMessage = null;
        this.healthStatus = "healthy";
        this.lastHealthAt = OffsetDateTime.now();
        this.startedAt = OffsetDateTime.now();
    }

    /**
     * 部署失败。
     *
     * @param errorMessage 原因
     */
    public void markFailed(String errorMessage) {
        this.status = InstanceStatus.FAILED;
        this.healthStatus = "unhealthy";
        this.errorMessage = errorMessage;
    }

    /** 进入停止中（已下发 runtime cancel，等待确认/超时）。 */
    public void markStopping() {
        this.status = InstanceStatus.STOPPING;
        this.healthStatus = "unknown";
        this.errorMessage = null;
    }

    /**
     * 更新健康探测结果。
     *
     * @param healthy 是否就绪
     */
    public void updateHealth(boolean healthy) {
        this.healthStatus = healthy ? "healthy" : "unhealthy";
        this.lastHealthAt = OffsetDateTime.now();
    }

    /** 停止。 */
    public void markStopped() {
        this.status = InstanceStatus.STOPPED;
        this.healthStatus = "unknown";
        this.stoppedAt = OffsetDateTime.now();
    }

    /**
     * 是否可删除（STOPPED/FAILED）。
     *
     * @return 可删除返回 true
     */
    public boolean isDeletable() {
        return status != null && status.isDeletable();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Long getArtifactId() {
        return artifactId;
    }

    public void setArtifactId(Long artifactId) {
        this.artifactId = artifactId;
    }

    public Long getBaseModelId() {
        return baseModelId;
    }

    public void setBaseModelId(Long baseModelId) {
        this.baseModelId = baseModelId;
    }

    public Engine getEngine() {
        return engine;
    }

    public void setEngine(Engine engine) {
        this.engine = engine;
    }

    public String getEngineVersion() {
        return engineVersion;
    }

    public void setEngineVersion(String engineVersion) {
        this.engineVersion = engineVersion;
    }

    public String getDeploymentType() {
        return deploymentType;
    }

    public void setDeploymentType(String deploymentType) {
        this.deploymentType = deploymentType;
    }

    public String getEndpointUrl() {
        return endpointUrl;
    }

    public void setEndpointUrl(String endpointUrl) {
        this.endpointUrl = endpointUrl;
    }

    public String getApiKeyHash() {
        return apiKeyHash;
    }

    public void setApiKeyHash(String apiKeyHash) {
        this.apiKeyHash = apiKeyHash;
    }

    public String getApiKeyPrefix() {
        return apiKeyPrefix;
    }

    public void setApiKeyPrefix(String apiKeyPrefix) {
        this.apiKeyPrefix = apiKeyPrefix;
    }

    public OffsetDateTime getApiKeyCreatedAt() {
        return apiKeyCreatedAt;
    }

    public void setApiKeyCreatedAt(OffsetDateTime apiKeyCreatedAt) {
        this.apiKeyCreatedAt = apiKeyCreatedAt;
    }

    public OffsetDateTime getApiKeyRevokedAt() {
        return apiKeyRevokedAt;
    }

    public void setApiKeyRevokedAt(OffsetDateTime apiKeyRevokedAt) {
        this.apiKeyRevokedAt = apiKeyRevokedAt;
    }

    /**
     * 写入新 Key 的 hash/前缀。
     *
     * @param hash    SHA-256 hex
     * @param prefix  展示前缀
     */
    public void issueApiKey(String hash, String prefix) {
        this.apiKeyHash = hash;
        this.apiKeyPrefix = prefix;
        this.apiKeyCreatedAt = OffsetDateTime.now();
        this.apiKeyRevokedAt = null;
    }

    /** 撤销当前 Key。 */
    public void revokeApiKey() {
        this.apiKeyRevokedAt = OffsetDateTime.now();
    }

    /** 是否处于临时免密有效期。 */
    public boolean isAuthDisabled() {
        return "none".equalsIgnoreCase(authMode)
                && authDisabledUntil != null
                && authDisabledUntil.isAfter(OffsetDateTime.now());
    }

    /**
     * 开启临时免密。
     *
     * @param until 到期时间
     */
    public void disableAuth(OffsetDateTime until) {
        this.authMode = "none";
        this.authDisabledUntil = until;
    }

    /** 恢复 API Key 鉴权。 */
    public void enableAuth() {
        this.authMode = "api_key";
        this.authDisabledUntil = null;
    }

    public String getAuthMode() {
        return authMode;
    }

    public void setAuthMode(String authMode) {
        this.authMode = authMode;
    }

    public OffsetDateTime getAuthDisabledUntil() {
        return authDisabledUntil;
    }

    public void setAuthDisabledUntil(OffsetDateTime authDisabledUntil) {
        this.authDisabledUntil = authDisabledUntil;
    }

    public Boolean getOpenaiCompatible() {
        return openaiCompatible;
    }

    public void setOpenaiCompatible(Boolean openaiCompatible) {
        this.openaiCompatible = openaiCompatible;
    }

    public Integer getReplicas() {
        return replicas;
    }

    public void setReplicas(Integer replicas) {
        this.replicas = replicas;
    }

    public String getGpuType() {
        return gpuType;
    }

    public void setGpuType(String gpuType) {
        this.gpuType = gpuType;
    }

    public Integer getGpuCount() {
        return gpuCount;
    }

    public void setGpuCount(Integer gpuCount) {
        this.gpuCount = gpuCount;
    }

    public String getNodeName() {
        return nodeName;
    }

    public void setNodeName(String nodeName) {
        this.nodeName = nodeName;
    }

    public String getResourceSpecJson() {
        return resourceSpecJson;
    }

    public void setResourceSpecJson(String resourceSpecJson) {
        this.resourceSpecJson = resourceSpecJson;
    }

    public String getConfigJson() {
        return configJson;
    }

    public void setConfigJson(String configJson) {
        this.configJson = configJson;
    }

    public String getHealthStatus() {
        return healthStatus;
    }

    public void setHealthStatus(String healthStatus) {
        this.healthStatus = healthStatus;
    }

    public OffsetDateTime getLastHealthAt() {
        return lastHealthAt;
    }

    public void setLastHealthAt(OffsetDateTime lastHealthAt) {
        this.lastHealthAt = lastHealthAt;
    }

    public String getMetricsJson() {
        return metricsJson;
    }

    public void setMetricsJson(String metricsJson) {
        this.metricsJson = metricsJson;
    }

    public InstanceStatus getStatus() {
        return status;
    }

    public void setStatus(InstanceStatus status) {
        this.status = status;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public OffsetDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(OffsetDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public OffsetDateTime getStoppedAt() {
        return stoppedAt;
    }

    public void setStoppedAt(OffsetDateTime stoppedAt) {
        this.stoppedAt = stoppedAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public String getPrecision() {
        return precision;
    }

    public void setPrecision(String precision) {
        this.precision = precision;
    }

    public String getDevice() {
        return device;
    }

    public void setDevice(String device) {
        this.device = device;
    }

    public Integer getMaxLoras() {
        return maxLoras;
    }

    public void setMaxLoras(Integer maxLoras) {
        this.maxLoras = maxLoras;
    }

    public Integer getMaxLoraRank() {
        return maxLoraRank;
    }

    public void setMaxLoraRank(Integer maxLoraRank) {
        this.maxLoraRank = maxLoraRank;
    }

    public String getLoraName() {
        return loraName;
    }

    public void setLoraName(String loraName) {
        this.loraName = loraName;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
