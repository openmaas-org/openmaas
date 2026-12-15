/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.domain.entity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * 租户每日用量（计量）。
 *
 * <p>分层：domain，零框架依赖。</p>
 */
public class UsageDaily {

    /** 指标：助手调用次数。 */
    public static final String METRIC_ASSISTANT_CALLS = "assistant.calls";
    /** 指标：助手 Token 数。 */
    public static final String METRIC_ASSISTANT_TOKENS = "assistant.tokens";
    /** 指标：训练秒数。 */
    public static final String METRIC_TRAINING_SECONDS = "training.seconds";
    /** 指标：GPU 秒数。 */
    public static final String METRIC_GPU_SECONDS = "gpu.seconds";

    private Long id;
    private Long tenantId;
    private LocalDate usageDate;
    private String metric;
    private BigDecimal quantity;
    private BigDecimal costYuan;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public LocalDate getUsageDate() { return usageDate; }
    public void setUsageDate(LocalDate usageDate) { this.usageDate = usageDate; }
    public String getMetric() { return metric; }
    public void setMetric(String metric) { this.metric = metric; }
    public BigDecimal getQuantity() { return quantity; }
    public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
    public BigDecimal getCostYuan() { return costYuan; }
    public void setCostYuan(BigDecimal costYuan) { this.costYuan = costYuan; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
