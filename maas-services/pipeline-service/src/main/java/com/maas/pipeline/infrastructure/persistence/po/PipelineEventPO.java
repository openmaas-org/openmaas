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
 * 流水线事件持久化对象。
 *
 * <p>分层：infrastructure。</p>
 */
@TableName("pipeline_stage_event")
public class PipelineEventPO {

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
    /** 类型。 */
    private String type;
    /** 负载。 */
    private String payloadJson;
    /** 触发者。 */
    private String actor;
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
    /** 类型。 */
    public String getType() { return type; }
    /** 设置类型。 */
    public void setType(String type) { this.type = type; }
    /** 负载。 */
    public String getPayloadJson() { return payloadJson; }
    /** 设置负载。 */
    public void setPayloadJson(String payloadJson) { this.payloadJson = payloadJson; }
    /** 触发者。 */
    public String getActor() { return actor; }
    /** 设置触发者。 */
    public void setActor(String actor) { this.actor = actor; }
    /** 创建时间。 */
    public OffsetDateTime getCreatedAt() { return createdAt; }
    /** 设置创建时间。 */
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
