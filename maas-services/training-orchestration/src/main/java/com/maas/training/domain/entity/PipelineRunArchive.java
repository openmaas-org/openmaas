/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.domain.entity;

import java.time.OffsetDateTime;

/**
 * 流水线运行归档。
 *
 * <p>分层：domain。承载 Runner 运行记录 JSON，供 Redis 过期后审计查询。</p>
 */
public class PipelineRunArchive {

    private String runId;
    private String status;
    private String payloadJson;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    /** 运行 ID。 */
    public String getRunId() { return runId; }

    /** 设置运行 ID。 */
    public void setRunId(String runId) { this.runId = runId; }

    /** 状态。 */
    public String getStatus() { return status; }

    /** 设置状态。 */
    public void setStatus(String status) { this.status = status; }

    /** 完整 JSON。 */
    public String getPayloadJson() { return payloadJson; }

    /** 设置完整 JSON。 */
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
