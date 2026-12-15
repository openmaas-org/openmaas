/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.entity;

import com.maas.basemodel.domain.vo.ModelStatus;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 基模聚合根。
 *
 * <p>分层：domain —— 纯业务模型，零框架依赖，不感知租户/持久化。</p>
 * <p>职责：承载基模元信息与状态流转（注册、标记可用、下线、软删）及可拉取性判断。</p>
 * <p>边界：下载、HTTP、MinIO、WebSocket 等基础设施行为不在本类内。</p>
 */
public class BaseModel {

    private Long id;
    private String name;
    private String family;
    private String provider;
    private String parameterScale;
    private Long parameterCount;
    private String licenseType;
    private Boolean licenseCommercialOk;
    private Integer contextLength;
    private Integer numLayers;
    private Integer numKvHeads;
    private Integer headDim;
    private Integer hiddenSize;
    private String tokenizer;
    private String chatTemplate;
    private String quantFormat;
    private String quantBits;
    private String weightFormat;
    private String modelUri;
    private Long sizeBytes;
    private String checksum;
    private String source;
    private String sourceRepoId;
    private String sourceRevision;
    private String mirrorEndpoint;
    /** 模态: text/image/audio/video/multimodal，可空。 */
    private String modality;
    /** 任务类型（HF pipeline_tag），可空。 */
    private String taskType;
    private Boolean requiresProcessor;
    private List<String> tags;
    private ModelStatus status;
    private String description;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    /**
     * 是否允许发起拉取。
     *
     * <p>已废弃模型不可再拉取；离线/已可用模型允许重新拉取。</p>
     *
     * @return 可拉取返回 true
     */
    public boolean isPullable() {
        return status != ModelStatus.DEPRECATED;
    }

    /**
     * 是否具备可拉取的来源信息。
     *
     * @return source=hf 且 repoId 非空时返回 true
     */
    public boolean hasHfSource() {
        return "hf".equalsIgnoreCase(source) && sourceRepoId != null && !sourceRepoId.isBlank();
    }

    /**
     * 标记为可用，并回写拉取产物信息。
     *
     * @param modelUri  MinIO 存储前缀
     * @param sizeBytes 模型总体积（字节）
     * @param checksum  整体 sha256
     * @throws IllegalStateException 已废弃模型调用时
     */
    public void markAvailable(String modelUri, long sizeBytes, String checksum) {
        if (!isPullable()) {
            throw new IllegalStateException("deprecated model cannot become available");
        }
        this.modelUri = modelUri;
        this.sizeBytes = sizeBytes;
        this.checksum = checksum;
        this.status = ModelStatus.AVAILABLE;
    }

    /** 标记为下线。 */
    public void markOffline() {
        this.status = ModelStatus.OFFLINE;
    }

    /** 更新描述性字段（不含来源/存储/状态）。 */
    public void updateBasic(String name, String family, String provider, String parameterScale,
                            Long parameterCount, String licenseType, Boolean licenseCommercialOk,
                            Integer contextLength, String tokenizer, String modality, String taskType,
                            String chatTemplate, List<String> tags, String description) {
        this.name = name;
        this.family = family;
        this.provider = provider;
        this.parameterScale = parameterScale;
        this.parameterCount = parameterCount;
        this.licenseType = licenseType;
        this.licenseCommercialOk = licenseCommercialOk;
        this.contextLength = contextLength;
        this.tokenizer = tokenizer;
        this.modality = modality;
        this.taskType = taskType;
        this.chatTemplate = chatTemplate;
        this.tags = tags;
        this.description = description;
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

    public String getFamily() {
        return family;
    }

    public void setFamily(String family) {
        this.family = family;
    }

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getParameterScale() {
        return parameterScale;
    }

    public void setParameterScale(String parameterScale) {
        this.parameterScale = parameterScale;
    }

    public Long getParameterCount() {
        return parameterCount;
    }

    public void setParameterCount(Long parameterCount) {
        this.parameterCount = parameterCount;
    }

    public String getLicenseType() {
        return licenseType;
    }

    public void setLicenseType(String licenseType) {
        this.licenseType = licenseType;
    }

    public Boolean getLicenseCommercialOk() {
        return licenseCommercialOk;
    }

    public void setLicenseCommercialOk(Boolean licenseCommercialOk) {
        this.licenseCommercialOk = licenseCommercialOk;
    }

    public Integer getContextLength() {
        return contextLength;
    }

    public void setContextLength(Integer contextLength) {
        this.contextLength = contextLength;
    }

    public Integer getNumLayers() {
        return numLayers;
    }

    public void setNumLayers(Integer numLayers) {
        this.numLayers = numLayers;
    }

    public Integer getNumKvHeads() {
        return numKvHeads;
    }

    public void setNumKvHeads(Integer numKvHeads) {
        this.numKvHeads = numKvHeads;
    }

    public Integer getHeadDim() {
        return headDim;
    }

    public void setHeadDim(Integer headDim) {
        this.headDim = headDim;
    }

    public Integer getHiddenSize() {
        return hiddenSize;
    }

    public void setHiddenSize(Integer hiddenSize) {
        this.hiddenSize = hiddenSize;
    }

    public String getTokenizer() {
        return tokenizer;
    }

    public void setTokenizer(String tokenizer) {
        this.tokenizer = tokenizer;
    }

    public String getChatTemplate() {
        return chatTemplate;
    }

    public void setChatTemplate(String chatTemplate) {
        this.chatTemplate = chatTemplate;
    }

    public String getQuantFormat() {
        return quantFormat;
    }

    public void setQuantFormat(String quantFormat) {
        this.quantFormat = quantFormat;
    }

    public String getQuantBits() {
        return quantBits;
    }

    public void setQuantBits(String quantBits) {
        this.quantBits = quantBits;
    }

    public String getWeightFormat() {
        return weightFormat;
    }

    public void setWeightFormat(String weightFormat) {
        this.weightFormat = weightFormat;
    }

    public String getModelUri() {
        return modelUri;
    }

    public void setModelUri(String modelUri) {
        this.modelUri = modelUri;
    }

    public Long getSizeBytes() {
        return sizeBytes;
    }

    public void setSizeBytes(Long sizeBytes) {
        this.sizeBytes = sizeBytes;
    }

    public String getChecksum() {
        return checksum;
    }

    public void setChecksum(String checksum) {
        this.checksum = checksum;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public String getSourceRepoId() {
        return sourceRepoId;
    }

    public void setSourceRepoId(String sourceRepoId) {
        this.sourceRepoId = sourceRepoId;
    }

    public String getSourceRevision() {
        return sourceRevision;
    }

    public void setSourceRevision(String sourceRevision) {
        this.sourceRevision = sourceRevision;
    }

    public String getMirrorEndpoint() {
        return mirrorEndpoint;
    }

    public void setMirrorEndpoint(String mirrorEndpoint) {
        this.mirrorEndpoint = mirrorEndpoint;
    }

    public String getModality() {
        return modality;
    }

    public void setModality(String modality) {
        this.modality = modality;
    }

    public String getTaskType() {
        return taskType;
    }

    public void setTaskType(String taskType) {
        this.taskType = taskType;
    }

    public Boolean getRequiresProcessor() {
        return requiresProcessor;
    }

    public void setRequiresProcessor(Boolean requiresProcessor) {
        this.requiresProcessor = requiresProcessor;
    }

    public List<String> getTags() {
        return tags;
    }

    public void setTags(List<String> tags) {
        this.tags = tags;
    }

    public ModelStatus getStatus() {
        return status;
    }

    public void setStatus(ModelStatus status) {
        this.status = status;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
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
}
