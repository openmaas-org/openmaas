/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.entity;

import java.time.OffsetDateTime;

/**
 * 推理路由事件：权重变更、审批与自动回滚审计。
 *
 * <p>分层：domain。</p>
 */
public class InferenceRouteEvent {

    private Long id;
    private Long tenantId;
    private Long routeId;
    private String eventType;
    private Integer fromWeight;
    private Integer toWeight;
    private String fromStatus;
    private String toStatus;
    private String reason;
    private String metricsJson;
    private String operator;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public Long getRouteId() { return routeId; }
    public void setRouteId(Long routeId) { this.routeId = routeId; }
    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }
    public Integer getFromWeight() { return fromWeight; }
    public void setFromWeight(Integer fromWeight) { this.fromWeight = fromWeight; }
    public Integer getToWeight() { return toWeight; }
    public void setToWeight(Integer toWeight) { this.toWeight = toWeight; }
    public String getFromStatus() { return fromStatus; }
    public void setFromStatus(String fromStatus) { this.fromStatus = fromStatus; }
    public String getToStatus() { return toStatus; }
    public void setToStatus(String toStatus) { this.toStatus = toStatus; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getMetricsJson() { return metricsJson; }
    public void setMetricsJson(String metricsJson) { this.metricsJson = metricsJson; }
    public String getOperator() { return operator; }
    public void setOperator(String operator) { this.operator = operator; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
