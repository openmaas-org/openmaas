/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.entity;

import com.maas.dataset.domain.vo.DatasetPurpose;

/**
 * 逻辑数据资产。
 *
 * <p>分层：domain。一个资产下可有多个不可变版本；name 创建后不改名。</p>
 */
public class DatasetAsset {

    private Long id;
    private Long tenantId;
    private String name;
    private String displayName;
    private DatasetPurpose purpose;
    private String owner;
    private String description;
    private String accessLevel;
    private String status;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public DatasetPurpose getPurpose() { return purpose; }
    public void setPurpose(DatasetPurpose purpose) { this.purpose = purpose; }
    public String getOwner() { return owner; }
    public void setOwner(String owner) { this.owner = owner; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getAccessLevel() { return accessLevel; }
    public void setAccessLevel(String accessLevel) { this.accessLevel = accessLevel; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
