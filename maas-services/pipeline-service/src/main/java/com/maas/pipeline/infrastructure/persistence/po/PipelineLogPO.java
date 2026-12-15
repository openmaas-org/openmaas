/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

/**
 * 流水线日志持久化对象。
 *
 * <p>分层：infrastructure。</p>
 */
@TableName("pipeline_run_log")
public class PipelineLogPO {

    /** 主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 租户。 */
    private Long tenantId;
    /** 运行 ID。 */
    private String runId;
    /** 阶段键。 */
    private String stageKey;
    /** 序号。 */
    private Long seq;
    /** 日志行。 */
    private String line;
    /** 创建时间。 */
    private OffsetDateTime createdAt;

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
    /** 序号。 */
    public Long getSeq() { return seq; }
    /** 设置序号。 */
    public void setSeq(Long seq) { this.seq = seq; }
    /** 日志行。 */
    public String getLine() { return line; }
    /** 设置日志行。 */
    public void setLine(String line) { this.line = line; }
    /** 创建时间。 */
    public OffsetDateTime getCreatedAt() { return createdAt; }
    /** 设置创建时间。 */
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
