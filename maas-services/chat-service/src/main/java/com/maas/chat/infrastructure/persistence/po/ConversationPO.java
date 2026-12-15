/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;

import java.time.OffsetDateTime;

/** 会话持久化对象（chat_conversation）。 */
@TableName("chat_conversation")
public class ConversationPO {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long tenantId;
    private Long ownerUserId;
    private String kind;
    private Long humanParticipantId;
    private Long botParticipantId;
    private Long peerUserId;
    private Long peerParticipantId;
    private Long ownerLastReadSeq;
    private Long peerLastReadSeq;
    private Long ownerVoicePlayedSeq;
    private Long peerVoicePlayedSeq;
    private OffsetDateTime ownerLastReadAt;
    private OffsetDateTime peerLastReadAt;
    private String title;
    private Long lastMessageSeq;
    private Long lastEventSeq;
    private Integer msgCount;
    private OffsetDateTime lastMessageAt;
    private Boolean autoTranslate;
    private Boolean autoSpeak;

    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updatedAt;

    @TableLogic
    private Integer deleted;

    @Version
    private Integer version;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getTenantId() {
        return tenantId;
    }

    public void setTenantId(Long tenantId) {
        this.tenantId = tenantId;
    }

    public Long getOwnerUserId() {
        return ownerUserId;
    }

    public void setOwnerUserId(Long ownerUserId) {
        this.ownerUserId = ownerUserId;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public Long getHumanParticipantId() {
        return humanParticipantId;
    }

    public void setHumanParticipantId(Long humanParticipantId) {
        this.humanParticipantId = humanParticipantId;
    }

    public Long getBotParticipantId() {
        return botParticipantId;
    }

    public void setBotParticipantId(Long botParticipantId) {
        this.botParticipantId = botParticipantId;
    }

    public Long getPeerUserId() {
        return peerUserId;
    }

    public void setPeerUserId(Long peerUserId) {
        this.peerUserId = peerUserId;
    }

    public Long getPeerParticipantId() {
        return peerParticipantId;
    }

    public void setPeerParticipantId(Long peerParticipantId) {
        this.peerParticipantId = peerParticipantId;
    }

    public Long getOwnerLastReadSeq() {
        return ownerLastReadSeq;
    }

    public void setOwnerLastReadSeq(Long ownerLastReadSeq) {
        this.ownerLastReadSeq = ownerLastReadSeq;
    }

    public Long getPeerLastReadSeq() {
        return peerLastReadSeq;
    }

    public void setPeerLastReadSeq(Long peerLastReadSeq) {
        this.peerLastReadSeq = peerLastReadSeq;
    }

    public Long getOwnerVoicePlayedSeq() {
        return ownerVoicePlayedSeq;
    }

    public void setOwnerVoicePlayedSeq(Long ownerVoicePlayedSeq) {
        this.ownerVoicePlayedSeq = ownerVoicePlayedSeq;
    }

    public Long getPeerVoicePlayedSeq() {
        return peerVoicePlayedSeq;
    }

    public void setPeerVoicePlayedSeq(Long peerVoicePlayedSeq) {
        this.peerVoicePlayedSeq = peerVoicePlayedSeq;
    }

    public OffsetDateTime getOwnerLastReadAt() {
        return ownerLastReadAt;
    }

    public void setOwnerLastReadAt(OffsetDateTime ownerLastReadAt) {
        this.ownerLastReadAt = ownerLastReadAt;
    }

    public OffsetDateTime getPeerLastReadAt() {
        return peerLastReadAt;
    }

    public void setPeerLastReadAt(OffsetDateTime peerLastReadAt) {
        this.peerLastReadAt = peerLastReadAt;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public Long getLastMessageSeq() {
        return lastMessageSeq;
    }

    public void setLastMessageSeq(Long lastMessageSeq) {
        this.lastMessageSeq = lastMessageSeq;
    }

    public Long getLastEventSeq() {
        return lastEventSeq;
    }

    public void setLastEventSeq(Long lastEventSeq) {
        this.lastEventSeq = lastEventSeq;
    }

    public Integer getMsgCount() {
        return msgCount;
    }

    public void setMsgCount(Integer msgCount) {
        this.msgCount = msgCount;
    }

    public OffsetDateTime getLastMessageAt() {
        return lastMessageAt;
    }

    public void setLastMessageAt(OffsetDateTime lastMessageAt) {
        this.lastMessageAt = lastMessageAt;
    }

    public Boolean getAutoTranslate() { return autoTranslate; }
    public void setAutoTranslate(Boolean autoTranslate) { this.autoTranslate = autoTranslate; }
    public Boolean getAutoSpeak() { return autoSpeak; }
    public void setAutoSpeak(Boolean autoSpeak) { this.autoSpeak = autoSpeak; }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Integer getDeleted() {
        return deleted;
    }

    public void setDeleted(Integer deleted) {
        this.deleted = deleted;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }
}
