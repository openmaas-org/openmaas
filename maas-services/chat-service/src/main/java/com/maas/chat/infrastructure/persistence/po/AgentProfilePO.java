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
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 机器人角色卡持久化对象（chat_agent_profile）。 */
@TableName("chat_agent_profile")
public class AgentProfilePO {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long tenantId;
    private Long participantId;
    private String systemPrompt;
    private String greeting;
    private String voiceId;
    private BigDecimal speechSpeed;
    private String model;
    private Long modelProfileId;
    private String modelScope;
    private Integer maxReplyChars;
    private Boolean allowTables;
    private String nativeLanguage;
    private String secondaryLanguage;
    private String secondaryVoiceId;
    private String roleSpec;
    private String languagePolicy;

    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updatedAt;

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

    public Long getParticipantId() {
        return participantId;
    }

    public void setParticipantId(Long participantId) {
        this.participantId = participantId;
    }

    public String getSystemPrompt() {
        return systemPrompt;
    }

    public void setSystemPrompt(String systemPrompt) {
        this.systemPrompt = systemPrompt;
    }

    public String getGreeting() {
        return greeting;
    }

    public void setGreeting(String greeting) {
        this.greeting = greeting;
    }

    public String getVoiceId() {
        return voiceId;
    }

    public void setVoiceId(String voiceId) {
        this.voiceId = voiceId;
    }

    public BigDecimal getSpeechSpeed() {
        return speechSpeed;
    }

    public void setSpeechSpeed(BigDecimal speechSpeed) {
        this.speechSpeed = speechSpeed;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public Long getModelProfileId() {
        return modelProfileId;
    }

    public void setModelProfileId(Long modelProfileId) {
        this.modelProfileId = modelProfileId;
    }

    public String getModelScope() {
        return modelScope;
    }

    public void setModelScope(String modelScope) {
        this.modelScope = modelScope;
    }

    public Integer getMaxReplyChars() {
        return maxReplyChars;
    }

    public void setMaxReplyChars(Integer maxReplyChars) {
        this.maxReplyChars = maxReplyChars;
    }

    public Boolean getAllowTables() {
        return allowTables;
    }

    public void setAllowTables(Boolean allowTables) {
        this.allowTables = allowTables;
    }

    public String getNativeLanguage() {
        return nativeLanguage;
    }

    public void setNativeLanguage(String nativeLanguage) {
        this.nativeLanguage = nativeLanguage;
    }

    public String getSecondaryLanguage() {
        return secondaryLanguage;
    }

    public void setSecondaryLanguage(String secondaryLanguage) {
        this.secondaryLanguage = secondaryLanguage;
    }

    public String getSecondaryVoiceId() {
        return secondaryVoiceId;
    }

    public void setSecondaryVoiceId(String secondaryVoiceId) {
        this.secondaryVoiceId = secondaryVoiceId;
    }

    public String getRoleSpec() {
        return roleSpec;
    }

    public void setRoleSpec(String roleSpec) {
        this.roleSpec = roleSpec;
    }

    public String getLanguagePolicy() {
        return languagePolicy;
    }

    public void setLanguagePolicy(String languagePolicy) {
        this.languagePolicy = languagePolicy;
    }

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

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }
}
