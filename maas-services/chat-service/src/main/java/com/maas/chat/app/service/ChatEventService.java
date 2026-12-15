/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.chat.app.port.ChatEvent;
import com.maas.chat.app.port.ChatEventPublisher;
import com.maas.chat.infrastructure.persistence.mapper.ConversationMapper;
import com.maas.chat.infrastructure.persistence.mapper.TurnEventMapper;
import com.maas.chat.infrastructure.persistence.po.TurnEventPO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** durable 事件追加、重放与发布。 */
@Service
public class ChatEventService {

    private static final Logger log = LoggerFactory.getLogger(ChatEventService.class);

    private final ConversationMapper conversationMapper;
    private final TurnEventMapper eventMapper;
    private final ChatEventPublisher publisher;
    private final ObjectMapper objectMapper;

    public ChatEventService(ConversationMapper conversationMapper,
                            TurnEventMapper eventMapper,
                            ChatEventPublisher publisher,
                            ObjectMapper objectMapper) {
        this.conversationMapper = conversationMapper;
        this.eventMapper = eventMapper;
        this.publisher = publisher;
        this.objectMapper = objectMapper;
    }

    /**
     * 追加 durable 事件，并在事务提交后发布。
     *
     * @param tenantId       租户 ID
     * @param conversationId 会话 ID
     * @param turnId         turn ID
     * @param type           事件类型
     * @param stage          阶段
     * @param messageId      消息 ID
     * @param data           事件负载
     * @return 事件
     */
    public ChatEvent append(long tenantId, long conversationId, Long turnId, String type,
                            String stage, Long messageId, Map<String, Object> data) {
        Long seq = conversationMapper.nextEventSeq(conversationId, tenantId);
        if (seq == null) {
            log.warn("[CHAT EVENT] skip append, conversation missing or deleted conversation={} type={}",
                    conversationId, type);
            return null;
        }
        TurnEventPO po = new TurnEventPO();
        po.setTenantId(tenantId);
        po.setConversationId(conversationId);
        po.setTurnId(turnId);
        po.setSeq(seq);
        po.setType(type);
        po.setStage(stage);
        po.setMessageId(messageId);
        po.setPayloadJson(toJson(data));
        eventMapper.insert(po);

        ChatEvent event = new ChatEvent(String.valueOf(po.getId()), seq, type, conversationId,
                turnId, messageId, stage, OffsetDateTime.now(), data);
        afterCommit(event);
        return event;
    }

    /**
     * 发布 ephemeral 事件（delta/progress，不落库）。
     *
     * @param event 事件
     */
    public void publishEphemeral(ChatEvent event) {
        publisher.publish(event);
    }

    /**
     * 读取断点之后的 durable 事件。
     *
     * @param tenantId       租户 ID
     * @param conversationId 会话 ID
     * @param afterSeq       断点序号
     * @return 事件列表
     */
    public List<ChatEvent> eventsAfter(long tenantId, long conversationId, long afterSeq) {
        List<TurnEventPO> rows = eventMapper.selectList(new QueryWrapper<TurnEventPO>()
                .eq("tenant_id", tenantId)
                .eq("conversation_id", conversationId)
                .gt("seq", afterSeq)
                .orderByAsc("seq"));
        List<ChatEvent> events = new ArrayList<>(rows.size());
        for (TurnEventPO row : rows) {
            events.add(new ChatEvent(String.valueOf(row.getId()), row.getSeq(), row.getType(),
                    row.getConversationId(), row.getTurnId(), row.getMessageId(), row.getStage(),
                    row.getCreatedAt(), fromJson(row.getPayloadJson())));
        }
        return events;
    }

    private void afterCommit(ChatEvent event) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    publisher.publish(event);
                }
            });
        } else {
            publisher.publish(event);
        }
    }

    private String toJson(Map<String, Object> data) {
        try {
            return data == null ? null : objectMapper.writeValueAsString(data);
        } catch (Exception ex) {
            log.warn("[CHAT EVENT] serialize failed: {}", ex.getMessage());
            return null;
        }
    }

    private Object fromJson(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, Object.class);
        } catch (Exception ex) {
            return Map.of();
        }
    }
}
