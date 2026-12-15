/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.domain.entity;

import java.time.OffsetDateTime;

/**
 * 智伴消息实体。
 *
 * <p>分层：domain，零框架依赖。role 取值 user/assistant/system。</p>
 */
public class Message {

    /** 角色：用户。 */
    public static final String ROLE_USER = "user";
    /** 角色：助手。 */
    public static final String ROLE_ASSISTANT = "assistant";
    /** 角色：系统。 */
    public static final String ROLE_SYSTEM = "system";

    /** 主键。 */
    private Long id;
    /** 租户 ID。 */
    private Long tenantId;
    /** 会话 ID。 */
    private Long conversationId;
    /** 角色。 */
    private String role;
    /** 内容（Markdown 原文）。 */
    private String content;
    /** 实际模型名。 */
    private String model;
    /** 提示 token 数。 */
    private Integer promptTokens;
    /** 生成 token 数。 */
    private Integer completionTokens;
    /** 调用耗时（毫秒）。 */
    private Long latencyMs;
    /** 是否成功。 */
    private Boolean success;
    /** 失败原因。 */
    private String errorMessage;
    /** 参考来源（知识库命中，JSON 数组文本）。 */
    private String referencesJson;
    /** 创建时间。 */
    private OffsetDateTime createdAt;
    /** 乐观锁版本。 */
    private Integer version;

    /**
     * 构造用户消息。
     *
     * @param conversationId 会话 ID
     * @param content        内容
     * @return 用户消息
     */
    public static Message user(Long conversationId, String content) {
        Message message = new Message();
        message.setConversationId(conversationId);
        message.setRole(ROLE_USER);
        message.setContent(content);
        message.setSuccess(true);
        return message;
    }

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

    public Long getConversationId() {
        return conversationId;
    }

    public void setConversationId(Long conversationId) {
        this.conversationId = conversationId;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public Integer getPromptTokens() {
        return promptTokens;
    }

    public void setPromptTokens(Integer promptTokens) {
        this.promptTokens = promptTokens;
    }

    public Integer getCompletionTokens() {
        return completionTokens;
    }

    public void setCompletionTokens(Integer completionTokens) {
        this.completionTokens = completionTokens;
    }

    public Long getLatencyMs() {
        return latencyMs;
    }

    public void setLatencyMs(Long latencyMs) {
        this.latencyMs = latencyMs;
    }

    public Boolean getSuccess() {
        return success;
    }

    public void setSuccess(Boolean success) {
        this.success = success;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public String getReferencesJson() {
        return referencesJson;
    }

    public void setReferencesJson(String referencesJson) {
        this.referencesJson = referencesJson;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }
}
