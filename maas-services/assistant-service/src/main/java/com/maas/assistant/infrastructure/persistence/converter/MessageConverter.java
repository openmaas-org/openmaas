/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.infrastructure.persistence.converter;

import com.maas.assistant.domain.entity.Message;
import com.maas.assistant.infrastructure.persistence.po.MessagePO;

/**
 * 消息实体 ↔ PO 转换器。
 *
 * <p>分层：infrastructure。</p>
 */
public final class MessageConverter {

    private MessageConverter() {
    }

    /**
     * PO → 领域实体。
     *
     * @param po 持久化对象
     * @return 领域实体；po 为空返回 null
     */
    public static Message toDomain(MessagePO po) {
        if (po == null) {
            return null;
        }
        Message message = new Message();
        message.setId(po.getId());
        message.setTenantId(po.getTenantId());
        message.setConversationId(po.getConversationId());
        message.setRole(po.getRole());
        message.setContent(po.getContent());
        message.setModel(po.getModel());
        message.setPromptTokens(po.getPromptTokens());
        message.setCompletionTokens(po.getCompletionTokens());
        message.setLatencyMs(po.getLatencyMs());
        message.setSuccess(po.getSuccess());
        message.setErrorMessage(po.getErrorMessage());
        message.setReferencesJson(po.getReferencesJson());
        message.setCreatedAt(po.getCreatedAt());
        message.setVersion(po.getVersion());
        return message;
    }

    /**
     * 领域实体 → PO。
     *
     * @param message 领域实体
     * @return 持久化对象；message 为空返回 null
     */
    public static MessagePO toPo(Message message) {
        if (message == null) {
            return null;
        }
        MessagePO po = new MessagePO();
        po.setId(message.getId());
        po.setTenantId(message.getTenantId());
        po.setConversationId(message.getConversationId());
        po.setRole(message.getRole());
        po.setContent(message.getContent());
        po.setModel(message.getModel());
        po.setPromptTokens(message.getPromptTokens());
        po.setCompletionTokens(message.getCompletionTokens());
        po.setLatencyMs(message.getLatencyMs());
        po.setSuccess(message.getSuccess());
        po.setErrorMessage(message.getErrorMessage());
        po.setReferencesJson(message.getReferencesJson());
        po.setCreatedAt(message.getCreatedAt());
        po.setVersion(message.getVersion());
        return po;
    }
}
