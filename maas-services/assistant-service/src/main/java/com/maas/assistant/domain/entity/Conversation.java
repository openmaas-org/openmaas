/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.domain.entity;

import java.time.OffsetDateTime;

/**
 * 智伴会话聚合根。
 *
 * <p>分层：domain，零框架依赖。标题可由首条消息截断生成。</p>
 */
public class Conversation {

    /** 标题最大长度。 */
    private static final int TITLE_MAX = 40;

    /** 主键。 */
    private Long id;
    /** 租户 ID。 */
    private Long tenantId;
    /** 用户 ID（预留）。 */
    private Long userId;
    /** 会话标题。 */
    private String title;
    /** 模型名快照，可空。 */
    private String model;
    /** 消息条数。 */
    private Integer msgCount;
    /** 最后一条消息时间。 */
    private OffsetDateTime lastMessageAt;
    /** 创建时间。 */
    private OffsetDateTime createdAt;
    /** 更新时间。 */
    private OffsetDateTime updatedAt;
    /** 乐观锁版本。 */
    private Integer version;

    /**
     * 记录一条新消息：条数 +1、刷新最后消息时间；首条消息据内容生成标题。
     *
     * @param content 消息内容
     */
    public void recordMessage(String content) {
        if (msgCount == null || msgCount == 0) {
            setTitle(deriveTitle(content));
        }
        setMsgCount((msgCount == null ? 0 : msgCount) + 1);
        setLastMessageAt(OffsetDateTime.now());
    }

    /**
     * 由首条消息内容生成标题（去换行、截断）。
     *
     * @param content 消息内容
     * @return 标题
     */
    public static String deriveTitle(String content) {
        if (content == null || content.isBlank()) {
            return "新会话";
        }
        String flat = content.replaceAll("\\s+", " ").trim();
        return flat.length() <= TITLE_MAX ? flat : flat.substring(0, TITLE_MAX);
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

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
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
