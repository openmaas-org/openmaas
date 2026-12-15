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

/**
 * 流水线运行归档持久化对象。
 *
 * <p>分层：infrastructure。</p>
 */
@TableName("pipeline_run_archive")
public class PipelineRunArchivePO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String runId;
    private String status;
    private String payloadJson;
    private OffsetDateTime createdAt;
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

    /** 状态。 */
    public String getStatus() { return status; }

    /** 设置状态。 */
    public void setStatus(String status) { this.status = status; }

    /** JSON。 */
    public String getPayloadJson() { return payloadJson; }

    /** 设置 JSON。 */
    public void setPayloadJson(String payloadJson) { this.payloadJson = payloadJson; }

    /** 创建时间。 */
    public OffsetDateTime getCreatedAt() { return createdAt; }

    /** 设置创建时间。 */
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }

    /** 更新时间。 */
    public OffsetDateTime getUpdatedAt() { return updatedAt; }

    /** 设置更新时间。 */
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
