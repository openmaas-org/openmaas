/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.entity;

import java.time.OffsetDateTime;

/**
 * 推理路由聚合：stable/canary 端点、灰度权重与会话粘性。
 *
 * <p>分层：domain。状态：draft/canary/production/rolled_back。</p>
 */
public class InferenceRoute {

    private Long id;
    private Long tenantId;
    private String name;
    private Long stableEndpointId;
    private Long canaryEndpointId;
    private int canaryWeight;
    private String stickyKey;
    private String status;
    private String gatePolicyJson;
    private String createdBy;
    private String approvedBy;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    /** 调整灰度权重并按权重推导状态。 */
    public void applyWeight(int weight) {
        this.canaryWeight = Math.max(0, Math.min(100, weight));
        if (this.canaryWeight >= 100) {
            this.status = "production";
        } else if (this.canaryWeight > 0) {
            this.status = "canary";
        } else {
            this.status = "rolled_back";
        }
        this.updatedAt = OffsetDateTime.now();
    }

    /** 是否允许解析流量。 */
    public boolean resolvable() {
        return !"draft".equalsIgnoreCase(status);
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public Long getStableEndpointId() { return stableEndpointId; }
    public void setStableEndpointId(Long stableEndpointId) { this.stableEndpointId = stableEndpointId; }
    public Long getCanaryEndpointId() { return canaryEndpointId; }
    public void setCanaryEndpointId(Long canaryEndpointId) { this.canaryEndpointId = canaryEndpointId; }
    public int getCanaryWeight() { return canaryWeight; }
    public void setCanaryWeight(int canaryWeight) { this.canaryWeight = canaryWeight; }
    public String getStickyKey() { return stickyKey; }
    public void setStickyKey(String stickyKey) { this.stickyKey = stickyKey; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getGatePolicyJson() { return gatePolicyJson; }
    public void setGatePolicyJson(String gatePolicyJson) { this.gatePolicyJson = gatePolicyJson; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public String getApprovedBy() { return approvedBy; }
    public void setApprovedBy(String approvedBy) { this.approvedBy = approvedBy; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
