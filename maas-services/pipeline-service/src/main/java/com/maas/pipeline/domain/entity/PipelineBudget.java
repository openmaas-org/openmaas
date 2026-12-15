/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.entity;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * 流水线预算。
 *
 * <p>分层：domain。costCenterId 为空表示租户级预算。</p>
 */
public class PipelineBudget {
    /** 主键。 */
    private Long id;
    /** 租户。 */
    private Long tenantId;
    /** 成本中心。 */
    private Long costCenterId;
    /** 月份 yyyy-MM。 */
    private String periodMonth;
    /** 预算金额。 */
    private BigDecimal amountCny;
    /** 创建时间。 */
    private OffsetDateTime createdAt;
    /** 更新时间。 */
    private OffsetDateTime updatedAt;
    /** 主键。 */ public Long getId() { return id; }
    /** 设置主键。 */ public void setId(Long id) { this.id = id; }
    /** 租户。 */ public Long getTenantId() { return tenantId; }
    /** 设置租户。 */ public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    /** 成本中心。 */ public Long getCostCenterId() { return costCenterId; }
    /** 设置成本中心。 */ public void setCostCenterId(Long costCenterId) { this.costCenterId = costCenterId; }
    /** 月份。 */ public String getPeriodMonth() { return periodMonth; }
    /** 设置月份。 */ public void setPeriodMonth(String periodMonth) { this.periodMonth = periodMonth; }
    /** 金额。 */ public BigDecimal getAmountCny() { return amountCny; }
    /** 设置金额。 */ public void setAmountCny(BigDecimal amountCny) { this.amountCny = amountCny; }
    /** 创建时间。 */ public OffsetDateTime getCreatedAt() { return createdAt; }
    /** 设置创建时间。 */ public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    /** 更新时间。 */ public OffsetDateTime getUpdatedAt() { return updatedAt; }
    /** 设置更新时间。 */ public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
