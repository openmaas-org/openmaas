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

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 元境账号级语音偏好（chat_user_preference）。 */
@TableName("chat_user_preference")
public class UserPreferencePO {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long tenantId;
    private Long userId;
    private Boolean autoPlayVoiceSelf;
    private Boolean autoPlayVoicePeer;
    private Boolean autoReadTextSelf;
    private Boolean autoReadTextPeer;
    private Boolean allowDownload;
    private String ttsVoiceId;
    private BigDecimal ttsSpeed;
    private String ttsLanguage;
    private String translateTarget;
    private String delegationStyle;
    private String delegationPersona;
    private Integer delegationMaxChars;
    private String nativeLanguage;
    private String secondaryLanguage;
    private String userPersona;
    private Boolean autoTranslate;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    @Version
    private Integer version;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public Boolean getAutoPlayVoiceSelf() { return autoPlayVoiceSelf; }
    public void setAutoPlayVoiceSelf(Boolean value) { this.autoPlayVoiceSelf = value; }
    public Boolean getAutoPlayVoicePeer() { return autoPlayVoicePeer; }
    public void setAutoPlayVoicePeer(Boolean value) { this.autoPlayVoicePeer = value; }
    public Boolean getAutoReadTextSelf() { return autoReadTextSelf; }
    public void setAutoReadTextSelf(Boolean value) { this.autoReadTextSelf = value; }
    public Boolean getAutoReadTextPeer() { return autoReadTextPeer; }
    public void setAutoReadTextPeer(Boolean value) { this.autoReadTextPeer = value; }
    public Boolean getAllowDownload() { return allowDownload; }
    public void setAllowDownload(Boolean allowDownload) { this.allowDownload = allowDownload; }
    public String getTtsVoiceId() { return ttsVoiceId; }
    public void setTtsVoiceId(String ttsVoiceId) { this.ttsVoiceId = ttsVoiceId; }
    public BigDecimal getTtsSpeed() { return ttsSpeed; }
    public void setTtsSpeed(BigDecimal ttsSpeed) { this.ttsSpeed = ttsSpeed; }
    public String getTtsLanguage() { return ttsLanguage; }
    public void setTtsLanguage(String ttsLanguage) { this.ttsLanguage = ttsLanguage; }
    public String getTranslateTarget() { return translateTarget; }
    public void setTranslateTarget(String translateTarget) { this.translateTarget = translateTarget; }
    public String getDelegationStyle() { return delegationStyle; }
    public void setDelegationStyle(String delegationStyle) { this.delegationStyle = delegationStyle; }
    public String getDelegationPersona() { return delegationPersona; }
    public void setDelegationPersona(String delegationPersona) { this.delegationPersona = delegationPersona; }
    public Integer getDelegationMaxChars() { return delegationMaxChars; }
    public void setDelegationMaxChars(Integer delegationMaxChars) { this.delegationMaxChars = delegationMaxChars; }
    public String getNativeLanguage() { return nativeLanguage; }
    public void setNativeLanguage(String nativeLanguage) { this.nativeLanguage = nativeLanguage; }
    public String getSecondaryLanguage() { return secondaryLanguage; }
    public void setSecondaryLanguage(String secondaryLanguage) { this.secondaryLanguage = secondaryLanguage; }
    public String getUserPersona() { return userPersona; }
    public void setUserPersona(String userPersona) { this.userPersona = userPersona; }
    public Boolean getAutoTranslate() { return autoTranslate; }
    public void setAutoTranslate(Boolean autoTranslate) { this.autoTranslate = autoTranslate; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
}
