/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.adapter.web;

import com.maas.assistant.adapter.web.dto.ConversationResponse;
import com.maas.assistant.adapter.web.dto.MessageResponse;
import com.maas.assistant.app.port.ChatStreamSink;
import com.maas.assistant.domain.entity.Conversation;
import com.maas.assistant.domain.entity.Message;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 智伴 web 装配器：领域实体 → DTO。
 *
 * <p>分层：adapter/web。</p>
 */
@Component
public class AssistantWebAssembler {

    private final ObjectMapper objectMapper;

    public AssistantWebAssembler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 会话实体 → 视图。
     *
     * @param conversation 会话
     * @return 视图；输入为空返回 null
     */
    public ConversationResponse toResponse(Conversation conversation) {
        if (conversation == null) {
            return null;
        }
        return new ConversationResponse(conversation.getId(), conversation.getTenantId(),
                conversation.getTitle(), conversation.getModel(), conversation.getMsgCount(),
                conversation.getLastMessageAt(), conversation.getCreatedAt(),
                conversation.getUpdatedAt());
    }

    /**
     * 消息实体 → 视图。
     *
     * @param message 消息
     * @return 视图；输入为空返回 null
     */
    public MessageResponse toResponse(Message message) {
        if (message == null) {
            return null;
        }
        return new MessageResponse(message.getId(), message.getConversationId(), message.getRole(),
                message.getContent(), message.getModel(), message.getPromptTokens(),
                message.getCompletionTokens(), message.getLatencyMs(), message.getSuccess(),
                message.getErrorMessage(), parseReferences(message.getReferencesJson()),
                message.getCreatedAt());
    }

    /** 解析参考来源 JSON，失败返回 null。 */
    private List<ChatStreamSink.Reference> parseReferences(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<ChatStreamSink.Reference>>() {
            });
        } catch (Exception ex) {
            return null;
        }
    }
}
