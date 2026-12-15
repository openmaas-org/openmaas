/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

/**
 * 流水线阶段持久化对象。
 *
 * <p>分层：infrastructure。</p>
 */
@TableName("pipeline_stage")
public class PipelineStagePO {

    /** 主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 租户。 */
    private Long tenantId;
    /** 运行 ID。 */
    private String runId;
    /** 阶段键。 */
    private String stageKey;
    /** 顺序。 */
    private Integer stageOrder;
    /** 状态。 */
    private String status;
    /** 是否复用。 */
    private Boolean reused;
    /** 来源类型。 */
    private String sourceType;
    /** 来源 ID。 */
    private Long sourceId;
    /** 执行次数。 */
    private Integer attempt;
    /** 实际执行节点 ID。 */
    private String nodeId;
    /** 配置。 */
    private String configJson;
    /** 指标。 */
    private String metricsJson;
    /** 开始时间。 */
    private OffsetDateTime startedAt;
    /** 结束时间。 */
    private OffsetDateTime finishedAt;
    /** 错误码。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String errorCode;
    /** 错误信息。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String errorMessage;
    /** 创建时间。 */
    private OffsetDateTime createdAt;
    /** 更新时间。 */
    private OffsetDateTime updatedAt;

    /** 主键。 */
    public Long getId() { return id; }
    /** 设置主键。 */
    public void setId(Long id) { this.id = id; }
    /** 租户。 */
    public Long getTenantId() { return tenantId; }
    /** 设置租户。 */
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    /** 运行 ID。 */
    public String getRunId() { return runId; }
    /** 设置运行 ID。 */
    public void setRunId(String runId) { this.runId = runId; }
    /** 阶段键。 */
    public String getStageKey() { return stageKey; }
    /** 设置阶段键。 */
    public void setStageKey(String stageKey) { this.stageKey = stageKey; }
    /** 顺序。 */
    public Integer getStageOrder() { return stageOrder; }
    /** 设置顺序。 */
    public void setStageOrder(Integer stageOrder) { this.stageOrder = stageOrder; }
    /** 状态。 */
    public String getStatus() { return status; }
    /** 设置状态。 */
    public void setStatus(String status) { this.status = status; }
    /** 是否复用。 */
    public Boolean getReused() { return reused; }
    /** 设置复用。 */
    public void setReused(Boolean reused) { this.reused = reused; }
    /** 来源类型。 */
    public String getSourceType() { return sourceType; }
    /** 设置来源类型。 */
    public void setSourceType(String sourceType) { this.sourceType = sourceType; }
    /** 来源 ID。 */
    public Long getSourceId() { return sourceId; }
    /** 设置来源 ID。 */
    public void setSourceId(Long sourceId) { this.sourceId = sourceId; }
    /** 执行次数。 */
    public Integer getAttempt() { return attempt; }
    /** 设置执行次数。 */
    public void setAttempt(Integer attempt) { this.attempt = attempt; }
    /** 实际节点。 */
    public String getNodeId() { return nodeId; }
    /** 设置实际节点。 */
    public void setNodeId(String nodeId) { this.nodeId = nodeId; }
    /** 配置。 */
    public String getConfigJson() { return configJson; }
    /** 设置配置。 */
    public void setConfigJson(String configJson) { this.configJson = configJson; }
    /** 指标。 */
    public String getMetricsJson() { return metricsJson; }
    /** 设置指标。 */
    public void setMetricsJson(String metricsJson) { this.metricsJson = metricsJson; }
    /** 开始时间。 */
    public OffsetDateTime getStartedAt() { return startedAt; }
    /** 设置开始时间。 */
    public void setStartedAt(OffsetDateTime startedAt) { this.startedAt = startedAt; }
    /** 结束时间。 */
    public OffsetDateTime getFinishedAt() { return finishedAt; }
    /** 设置结束时间。 */
    public void setFinishedAt(OffsetDateTime finishedAt) { this.finishedAt = finishedAt; }
    /** 错误码。 */
    public String getErrorCode() { return errorCode; }
    /** 设置错误码。 */
    public void setErrorCode(String errorCode) { this.errorCode = errorCode; }
    /** 错误信息。 */
    public String getErrorMessage() { return errorMessage; }
    /** 设置错误信息。 */
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    /** 创建时间。 */
    public OffsetDateTime getCreatedAt() { return createdAt; }
    /** 设置创建时间。 */
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    /** 更新时间。 */
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    /** 设置更新时间。 */
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
