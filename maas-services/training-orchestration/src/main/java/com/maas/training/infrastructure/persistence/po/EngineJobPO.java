/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

/** 引擎作业只读详情持久化对象（training.engine_job）。分层：infrastructure。 */
@TableName("engine_job")
public class EngineJobPO {

    @TableId(type = IdType.INPUT)
    private String engineJobId;
    private Long tenantId;
    private Long trainingJobId;
    private String nodeId;
    private String image;
    private String containerId;
    private String status;
    private Integer exitCode;
    private OffsetDateTime createdAt;
    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;
    private OffsetDateTime updatedAt;

    public String getEngineJobId() { return engineJobId; }
    public void setEngineJobId(String v) { this.engineJobId = v; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long v) { this.tenantId = v; }
    public Long getTrainingJobId() { return trainingJobId; }
    public void setTrainingJobId(Long v) { this.trainingJobId = v; }
    public String getNodeId() { return nodeId; }
    public void setNodeId(String v) { this.nodeId = v; }
    public String getImage() { return image; }
    public void setImage(String v) { this.image = v; }
    public String getContainerId() { return containerId; }
    public void setContainerId(String v) { this.containerId = v; }
    public String getStatus() { return status; }
    public void setStatus(String v) { this.status = v; }
    public Integer getExitCode() { return exitCode; }
    public void setExitCode(Integer v) { this.exitCode = v; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime v) { this.createdAt = v; }
    public OffsetDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(OffsetDateTime v) { this.startedAt = v; }
    public OffsetDateTime getFinishedAt() { return finishedAt; }
    public void setFinishedAt(OffsetDateTime v) { this.finishedAt = v; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime v) { this.updatedAt = v; }
}
