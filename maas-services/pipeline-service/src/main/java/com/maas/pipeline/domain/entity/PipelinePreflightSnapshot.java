/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.entity;

import com.maas.pipeline.domain.vo.PreflightStatus;

import java.time.OffsetDateTime;

/**
 * 流水线预检快照。
 *
 * <p>分层：domain。快照不可变，规则升级不重算历史。</p>
 */
public class PipelinePreflightSnapshot {

    /** 主键。 */
    private Long id;
    /** 租户 ID。 */
    private Long tenantId;
    /** 运行 ID。 */
    private String runId;
    /** 预检状态。 */
    private PreflightStatus status;
    /** 规则版本。 */
    private String policyVersion;
    /** 检查项 JSON。 */
    private String checksJson;
    /** 已确认警告 JSON。 */
    private String confirmedWarnings;
    /** 执行人。 */
    private Long checkedBy;
    /** 预检时间。 */
    private OffsetDateTime checkedAt;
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
    /** 状态。 */
    public PreflightStatus getStatus() { return status; }
    /** 设置状态。 */
    public void setStatus(PreflightStatus status) { this.status = status; }
    /** 规则版本。 */
    public String getPolicyVersion() { return policyVersion; }
    /** 设置规则版本。 */
    public void setPolicyVersion(String policyVersion) { this.policyVersion = policyVersion; }
    /** 检查项。 */
    public String getChecksJson() { return checksJson; }
    /** 设置检查项。 */
    public void setChecksJson(String checksJson) { this.checksJson = checksJson; }
    /** 已确认警告。 */
    public String getConfirmedWarnings() { return confirmedWarnings; }
    /** 设置已确认警告。 */
    public void setConfirmedWarnings(String confirmedWarnings) { this.confirmedWarnings = confirmedWarnings; }
    /** 执行人。 */
    public Long getCheckedBy() { return checkedBy; }
    /** 设置执行人。 */
    public void setCheckedBy(Long checkedBy) { this.checkedBy = checkedBy; }
    /** 预检时间。 */
    public OffsetDateTime getCheckedAt() { return checkedAt; }
    /** 设置预检时间。 */
    public void setCheckedAt(OffsetDateTime checkedAt) { this.checkedAt = checkedAt; }
    /** 创建时间。 */
    public OffsetDateTime getCreatedAt() { return createdAt; }
    /** 设置创建时间。 */
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
