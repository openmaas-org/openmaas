/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.entity;

import java.math.BigDecimal;

/** 自动审批规则。 */
public class PipelineApprovalRule {
    /** 主键。 */ private Long id;
    /** 租户。 */ private Long tenantId;
    /** 名称。 */ private String name;
    /** 路径类型。 */ private String pathType;
    /** 最低预估成本。 */ private BigDecimal minEstimatedCny;
    /** 需要审批人数。 */ private int requiredApprovals;
    /** 审批层级 JSON。 */ private String levelsJson;
    /** 优先级。 */ private int priority;
    /** 是否启用。 */ private boolean enabled;
    /** 主键。 */ public Long getId() { return id; }
    /** 设置主键。 */ public void setId(Long id) { this.id = id; }
    /** 租户。 */ public Long getTenantId() { return tenantId; }
    /** 设置租户。 */ public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    /** 名称。 */ public String getName() { return name; }
    /** 设置名称。 */ public void setName(String name) { this.name = name; }
    /** 路径类型。 */ public String getPathType() { return pathType; }
    /** 设置路径类型。 */ public void setPathType(String pathType) { this.pathType = pathType; }
    /** 最低成本。 */ public BigDecimal getMinEstimatedCny() { return minEstimatedCny; }
    /** 设置最低成本。 */ public void setMinEstimatedCny(BigDecimal minEstimatedCny) { this.minEstimatedCny = minEstimatedCny; }
    /** 审批人数。 */ public int getRequiredApprovals() { return requiredApprovals; }
    /** 设置审批人数。 */ public void setRequiredApprovals(int requiredApprovals) { this.requiredApprovals = requiredApprovals; }
    /** 审批层级。 */ public String getLevelsJson() { return levelsJson; }
    /** 设置审批层级。 */ public void setLevelsJson(String levelsJson) { this.levelsJson = levelsJson; }
    /** 优先级。 */ public int getPriority() { return priority; }
    /** 设置优先级。 */ public void setPriority(int priority) { this.priority = priority; }
    /** 是否启用。 */ public boolean isEnabled() { return enabled; }
    /** 设置启用。 */ public void setEnabled(boolean enabled) { this.enabled = enabled; }
}
