/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;

import java.time.OffsetDateTime;

/** 压缩任务 PO。 */
@TableName("compression_job")
public class CompressionJobPO {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long tenantId;
    private String name;
    private Long sourceModelId;
    private Long sourceArtifactId;
    private String method;
    private String targetQuant;
    private Long calibrationDatasetId;
    private String configJson;
    private String resourceSpecJson;
    private String engineJobId;
    private Long outputArtifactId;
    private Long planId;
    private Long planRunId;
    private Long planStepRunId;
    private Integer progress;
    private String status;
    private String errorMessage;
    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;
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

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public Long getSourceModelId() { return sourceModelId; }
    public void setSourceModelId(Long sourceModelId) { this.sourceModelId = sourceModelId; }
    public Long getSourceArtifactId() { return sourceArtifactId; }
    public void setSourceArtifactId(Long sourceArtifactId) { this.sourceArtifactId = sourceArtifactId; }
    public String getMethod() { return method; }
    public void setMethod(String method) { this.method = method; }
    public String getTargetQuant() { return targetQuant; }
    public void setTargetQuant(String targetQuant) { this.targetQuant = targetQuant; }
    public Long getCalibrationDatasetId() { return calibrationDatasetId; }
    public void setCalibrationDatasetId(Long calibrationDatasetId) { this.calibrationDatasetId = calibrationDatasetId; }
    public String getConfigJson() { return configJson; }
    public void setConfigJson(String configJson) { this.configJson = configJson; }
    public String getResourceSpecJson() { return resourceSpecJson; }
    public void setResourceSpecJson(String resourceSpecJson) { this.resourceSpecJson = resourceSpecJson; }
    public String getEngineJobId() { return engineJobId; }
    public void setEngineJobId(String engineJobId) { this.engineJobId = engineJobId; }
    public Long getOutputArtifactId() { return outputArtifactId; }
    public void setOutputArtifactId(Long outputArtifactId) { this.outputArtifactId = outputArtifactId; }
    public Long getPlanId() { return planId; }
    public void setPlanId(Long planId) { this.planId = planId; }
    public Long getPlanRunId() { return planRunId; }
    public void setPlanRunId(Long planRunId) { this.planRunId = planRunId; }
    public Long getPlanStepRunId() { return planStepRunId; }
    public void setPlanStepRunId(Long planStepRunId) { this.planStepRunId = planStepRunId; }
    public Integer getProgress() { return progress; }
    public void setProgress(Integer progress) { this.progress = progress; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public OffsetDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(OffsetDateTime startedAt) { this.startedAt = startedAt; }
    public OffsetDateTime getFinishedAt() { return finishedAt; }
    public void setFinishedAt(OffsetDateTime finishedAt) { this.finishedAt = finishedAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public Long getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(Long updatedBy) { this.updatedBy = updatedBy; }
    public Integer getDeleted() { return deleted; }
    public void setDeleted(Integer deleted) { this.deleted = deleted; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
}
