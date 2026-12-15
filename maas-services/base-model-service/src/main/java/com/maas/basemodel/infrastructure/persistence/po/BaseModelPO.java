/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 基模持久化对象（base_model）。
 *
 * <p>分层：infrastructure。tags 使用 JacksonTypeHandler 映射 JSONB（需 JDBC URL 带
 * {@code stringtype=unspecified}）。</p>
 */
@TableName(value = "base_model", autoResultMap = true)
public class BaseModelPO {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID：插入时由租户拦截器自动注入，不在此显式赋值。 */
    private Long tenantId;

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

    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<String> tags;

    private String status;
    private String description;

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

    public Integer getNumLayers() { return numLayers; }
    public void setNumLayers(Integer numLayers) { this.numLayers = numLayers; }
    public Integer getNumKvHeads() { return numKvHeads; }
    public void setNumKvHeads(Integer numKvHeads) { this.numKvHeads = numKvHeads; }
    public Integer getHeadDim() { return headDim; }
    public void setHeadDim(Integer headDim) { this.headDim = headDim; }
    public Integer getHiddenSize() { return hiddenSize; }
    public void setHiddenSize(Integer hiddenSize) { this.hiddenSize = hiddenSize; }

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

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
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
}
