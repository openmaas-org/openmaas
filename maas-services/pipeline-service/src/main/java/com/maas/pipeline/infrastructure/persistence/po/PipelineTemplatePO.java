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
 * 流水线模板持久化对象。
 *
 * <p>分层：infrastructure。</p>
 */
@TableName("pipeline_template")
public class PipelineTemplatePO {

    /** 主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 租户。 */
    private Long tenantId;
    /** 名称。 */
    private String name;
    /** 路径。 */
    private String pathType;
    /** 模板键。 */
    private String templateKey;
    /** 配置。 */
    private String configJson;
    /** 可见性。 */
    private String visibility;
    /** 版本号。 */
    private Integer version;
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
    /** 路径。 */
    public String getPathType() { return pathType; }
    /** 设置路径。 */
    public void setPathType(String pathType) { this.pathType = pathType; }
    /** 模板键。 */
    public String getTemplateKey() { return templateKey; }
    /** 设置模板键。 */
    public void setTemplateKey(String templateKey) { this.templateKey = templateKey; }
    /** 配置。 */
    public String getConfigJson() { return configJson; }
    /** 设置配置。 */
    public void setConfigJson(String configJson) { this.configJson = configJson; }
    /** 可见性。 */
    public String getVisibility() { return visibility; }
    /** 设置可见性。 */
    public void setVisibility(String visibility) { this.visibility = visibility; }
    /** 版本号。 */
    public Integer getVersion() { return version; }
    /** 设置版本号。 */
    public void setVersion(Integer version) { this.version = version; }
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
