/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.entity;

import java.time.OffsetDateTime;

/**
 * 流水线成本中心（部门/项目）。
 *
 * <p>分层：domain。</p>
 */
public class PipelineCostCenter {
    /** 主键。 */
    private Long id;
    /** 租户。 */
    private Long tenantId;
    /** 父节点。 */
    private Long parentId;
    /** 类型。 */
    private String type;
    /** 编码。 */
    private String code;
    /** 名称。 */
    private String name;
    /** 状态。 */
    private String status;
    /** 创建时间。 */
    private OffsetDateTime createdAt;
    /** 更新时间。 */
    private OffsetDateTime updatedAt;
    /** 主键。 */ public Long getId() { return id; }
    /** 设置主键。 */ public void setId(Long id) { this.id = id; }
    /** 租户。 */ public Long getTenantId() { return tenantId; }
    /** 设置租户。 */ public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    /** 父节点。 */ public Long getParentId() { return parentId; }
    /** 设置父节点。 */ public void setParentId(Long parentId) { this.parentId = parentId; }
    /** 类型。 */ public String getType() { return type; }
    /** 设置类型。 */ public void setType(String type) { this.type = type; }
    /** 编码。 */ public String getCode() { return code; }
    /** 设置编码。 */ public void setCode(String code) { this.code = code; }
    /** 名称。 */ public String getName() { return name; }
    /** 设置名称。 */ public void setName(String name) { this.name = name; }
    /** 状态。 */ public String getStatus() { return status; }
    /** 设置状态。 */ public void setStatus(String status) { this.status = status; }
    /** 创建时间。 */ public OffsetDateTime getCreatedAt() { return createdAt; }
    /** 设置创建时间。 */ public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    /** 更新时间。 */ public OffsetDateTime getUpdatedAt() { return updatedAt; }
    /** 设置更新时间。 */ public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
