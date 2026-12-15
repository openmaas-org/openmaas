/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;

import java.time.OffsetDateTime;

/** 真人会话 AI 托管授权（chat_delegation）。 */
@TableName("chat_delegation")
public class DelegationPO {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long tenantId;
    private Long conversationId;
    private Long delegatorUserId;
    private Long delegatorParticipantId;
    private String mode;
    private String status;
    private Integer maxTurns;
    private Integer usedTurns;
    private OffsetDateTime expiresAt;
    private OffsetDateTime startedAt;
    private OffsetDateTime endedAt;
    private String lastError;
    private Long startMessageSeq;
    private Long endMessageSeq;
    private String endReason;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    @Version
    private Integer version;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public Long getConversationId() { return conversationId; }
    public void setConversationId(Long conversationId) { this.conversationId = conversationId; }
    public Long getDelegatorUserId() { return delegatorUserId; }
    public void setDelegatorUserId(Long delegatorUserId) { this.delegatorUserId = delegatorUserId; }
    public Long getDelegatorParticipantId() { return delegatorParticipantId; }
    public void setDelegatorParticipantId(Long delegatorParticipantId) { this.delegatorParticipantId = delegatorParticipantId; }
    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Integer getMaxTurns() { return maxTurns; }
    public void setMaxTurns(Integer maxTurns) { this.maxTurns = maxTurns; }
    public Integer getUsedTurns() { return usedTurns; }
    public void setUsedTurns(Integer usedTurns) { this.usedTurns = usedTurns; }
    public OffsetDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(OffsetDateTime expiresAt) { this.expiresAt = expiresAt; }
    public OffsetDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(OffsetDateTime startedAt) { this.startedAt = startedAt; }
    public OffsetDateTime getEndedAt() { return endedAt; }
    public void setEndedAt(OffsetDateTime endedAt) { this.endedAt = endedAt; }
    public String getLastError() { return lastError; }
    public void setLastError(String lastError) { this.lastError = lastError; }
    public Long getStartMessageSeq() { return startMessageSeq; }
    public void setStartMessageSeq(Long startMessageSeq) { this.startMessageSeq = startMessageSeq; }
    public Long getEndMessageSeq() { return endMessageSeq; }
    public void setEndMessageSeq(Long endMessageSeq) { this.endMessageSeq = endMessageSeq; }
    public String getEndReason() { return endReason; }
    public void setEndReason(String endReason) { this.endReason = endReason; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
}
