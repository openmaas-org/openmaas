/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.entity;

import java.time.OffsetDateTime;

/**
 * 流水线触发器。
 *
 * <p>分层：domain。支持 Cron 定时与 Webhook 触发。</p>
 */
public class PipelineTrigger {

    /** 主键。 */
    private Long id;
    /** 租户。 */
    private Long tenantId;
    /** 名称。 */
    private String name;
    /** 类型。 */
    private String triggerType;
    /** Cron 表达式。 */
    private String cronExpr;
    /** Webhook 令牌。 */
    private String webhookToken;
    /** 引用的流水线定义 ID（pipeline_template.id）。 */
    private Long pipelineId;
    /** 创建运行请求 JSON 快照。 */
    private String configJson;
    /** 是否启用。 */
    private boolean enabled;
    /** 下一次触发时间。 */
    private OffsetDateTime nextRunAt;
    /** 最近触发时间。 */
    private OffsetDateTime lastRunAt;
    /** 创建人。 */
    private Long createdBy;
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
    /** 名称。 */
    public String getName() { return name; }
    /** 设置名称。 */
    public void setName(String name) { this.name = name; }
    /** 类型。 */
    public String getTriggerType() { return triggerType; }
    /** 设置类型。 */
    public void setTriggerType(String triggerType) { this.triggerType = triggerType; }
    /** Cron。 */
    public String getCronExpr() { return cronExpr; }
    /** 设置 Cron。 */
    public void setCronExpr(String cronExpr) { this.cronExpr = cronExpr; }
    /** Webhook 令牌。 */
    public String getWebhookToken() { return webhookToken; }
    /** 设置 Webhook 令牌。 */
    public void setWebhookToken(String webhookToken) { this.webhookToken = webhookToken; }
    /** 流水线定义 ID。 */
    public Long getPipelineId() { return pipelineId; }
    /** 设置流水线定义 ID。 */
    public void setPipelineId(Long pipelineId) { this.pipelineId = pipelineId; }
    /** 配置 JSON。 */
    public String getConfigJson() { return configJson; }
    /** 设置配置 JSON。 */
    public void setConfigJson(String configJson) { this.configJson = configJson; }
    /** 是否启用。 */
    public boolean isEnabled() { return enabled; }
    /** 设置是否启用。 */
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    /** 下一次触发时间。 */
    public OffsetDateTime getNextRunAt() { return nextRunAt; }
    /** 设置下一次触发时间。 */
    public void setNextRunAt(OffsetDateTime nextRunAt) { this.nextRunAt = nextRunAt; }
    /** 最近触发时间。 */
    public OffsetDateTime getLastRunAt() { return lastRunAt; }
    /** 设置最近触发时间。 */
    public void setLastRunAt(OffsetDateTime lastRunAt) { this.lastRunAt = lastRunAt; }
    /** 创建人。 */
    public Long getCreatedBy() { return createdBy; }
    /** 设置创建人。 */
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    /** 创建时间。 */
    public OffsetDateTime getCreatedAt() { return createdAt; }
    /** 设置创建时间。 */
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    /** 更新时间。 */
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    /** 设置更新时间。 */
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
