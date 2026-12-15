/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

/** 租户 external LLM 策略。 */
@TableName("chat_llm_policy")
public class LlmPolicyPO {

    @TableId(type = IdType.INPUT)
    private Long tenantId;
    private Boolean externalEnabled;
    private OffsetDateTime egressAckedAt;
    private Long ackedBy;
    private OffsetDateTime updatedAt;

    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public Boolean getExternalEnabled() { return externalEnabled; }
    public void setExternalEnabled(Boolean externalEnabled) { this.externalEnabled = externalEnabled; }
    public OffsetDateTime getEgressAckedAt() { return egressAckedAt; }
    public void setEgressAckedAt(OffsetDateTime egressAckedAt) { this.egressAckedAt = egressAckedAt; }
    public Long getAckedBy() { return ackedBy; }
    public void setAckedBy(Long ackedBy) { this.ackedBy = ackedBy; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
