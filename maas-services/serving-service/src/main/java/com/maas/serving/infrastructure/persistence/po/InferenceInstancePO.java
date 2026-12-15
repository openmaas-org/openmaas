/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;

import java.time.OffsetDateTime;

/**
 * 推理实例持久化对象（inference_instance）。
 *
 * <p>分层：infrastructure。</p>
 */
@TableName("inference_instance")
public class InferenceInstancePO {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long tenantId;
    private String name;
    private Long artifactId;
    private Long baseModelId;
    private String engine;
    private String engineVersion;
    private String deploymentType;
    private String endpointUrl;
    private String apiKeyHash;
    private String apiKeyPrefix;
    private java.time.OffsetDateTime apiKeyCreatedAt;

    /** 撤销时间；轮换后需显式置 null 落库。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private java.time.OffsetDateTime apiKeyRevokedAt;
    private String authMode;
    private java.time.OffsetDateTime authDisabledUntil;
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
    private String status;

    /** 失败原因；置 null 时需显式落库（running 后清除旧错误）。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String errorMessage;
    private OffsetDateTime startedAt;
    private OffsetDateTime stoppedAt;

    /** 推理精度：bf16/fp16/fp32。 */
    private String precision;

    /** 设备：auto/rocm/cuda/cpu/dry-run。 */
    private String device;

    /** vLLM 最大并发 LoRA 数。 */
    private Integer maxLoras;

    /** vLLM 最大 LoRA rank。 */
    private Integer maxLoraRank;

    /** 平台内 LoRA 名称。 */
    private String loraName;

    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updatedAt;

    private Long createdBy;
    private Long updatedBy;

    @TableLogic
    private Integer deleted;

    @Version
    private Integer version;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getTenantId() {
        return tenantId;
    }

    public void setTenantId(Long tenantId) {
        this.tenantId = tenantId;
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

    public String getEngine() {
        return engine;
    }

    public void setEngine(String engine) {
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

    public java.time.OffsetDateTime getApiKeyCreatedAt() {
        return apiKeyCreatedAt;
    }

    public void setApiKeyCreatedAt(java.time.OffsetDateTime apiKeyCreatedAt) {
        this.apiKeyCreatedAt = apiKeyCreatedAt;
    }

    public java.time.OffsetDateTime getApiKeyRevokedAt() {
        return apiKeyRevokedAt;
    }

    public void setApiKeyRevokedAt(java.time.OffsetDateTime apiKeyRevokedAt) {
        this.apiKeyRevokedAt = apiKeyRevokedAt;
    }

    public String getAuthMode() {
        return authMode;
    }

    public void setAuthMode(String authMode) {
        this.authMode = authMode;
    }

    public java.time.OffsetDateTime getAuthDisabledUntil() {
        return authDisabledUntil;
    }

    public void setAuthDisabledUntil(java.time.OffsetDateTime authDisabledUntil) {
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

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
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

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Long getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(Long createdBy) {
        this.createdBy = createdBy;
    }

    public Long getUpdatedBy() {
        return updatedBy;
    }

    public void setUpdatedBy(Long updatedBy) {
        this.updatedBy = updatedBy;
    }

    public Integer getDeleted() {
        return deleted;
    }

    public void setDeleted(Integer deleted) {
        this.deleted = deleted;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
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
}
