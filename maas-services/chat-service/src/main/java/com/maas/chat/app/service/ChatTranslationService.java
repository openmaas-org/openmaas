/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.maas.chat.adapter.web.dto.ChatPreferenceView;
import com.maas.chat.adapter.web.dto.MessageTranslationView;
import com.maas.chat.app.port.BotReplyCompleted;
import com.maas.chat.app.port.HumanMessageCreated;
import com.maas.chat.app.port.UserTurnCreated;
import com.maas.chat.infrastructure.persistence.mapper.AgentProfileMapper;
import com.maas.chat.infrastructure.persistence.mapper.ConversationMapper;
import com.maas.chat.infrastructure.persistence.mapper.MessageMapper;
import com.maas.chat.infrastructure.persistence.mapper.MessageTranslationMapper;
import com.maas.chat.infrastructure.persistence.mapper.UserPreferenceMapper;
import com.maas.chat.infrastructure.persistence.po.AgentProfilePO;
import com.maas.chat.infrastructure.persistence.po.ConversationPO;
import com.maas.chat.infrastructure.persistence.po.MessagePO;
import com.maas.chat.infrastructure.persistence.po.MessageTranslationPO;
import com.maas.chat.infrastructure.persistence.po.UserPreferencePO;
import com.maas.chat.infrastructure.rpc.ChatTranslationClient;
import com.maas.common.core.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.OffsetDateTime;
import java.util.List;

/** 跨语言消息翻译：原文先落库，译文异步补齐。 */
@Service
public class ChatTranslationService {

    private static final Logger log = LoggerFactory.getLogger(ChatTranslationService.class);
    private static final String PENDING = "PENDING";
    private static final String READY = "READY";
    private static final String FAILED = "FAILED";

    private final ConversationMapper conversationMapper;
    private final MessageMapper messageMapper;
    private final MessageTranslationMapper translationMapper;
    private final AgentProfileMapper agentProfileMapper;
    private final UserPreferenceMapper preferenceMapper;
    private final ChatTranslationClient client;
    private final ChatEventService eventService;
    private final ThreadPoolTaskExecutor executor;

    public ChatTranslationService(ConversationMapper conversationMapper,
                                  MessageMapper messageMapper,
                                  MessageTranslationMapper translationMapper,
                                  AgentProfileMapper agentProfileMapper,
                                  UserPreferenceMapper preferenceMapper,
                                  ChatTranslationClient client,
                                  ChatEventService eventService,
                                  @Qualifier("chatTranslationExecutor") ThreadPoolTaskExecutor executor) {
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.translationMapper = translationMapper;
        this.agentProfileMapper = agentProfileMapper;
        this.preferenceMapper = preferenceMapper;
        this.client = client;
        this.eventService = eventService;
        this.executor = executor;
    }

    /** 用户 turn 提交后自动翻译。 */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onUserTurn(UserTurnCreated event) {
        schedule(event.tenantId(), event.conversationId(), event.userMessageId(), false);
    }

    /** 机器人回复完成后自动翻译。 */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onBotReply(BotReplyCompleted event) {
        schedule(event.tenantId(), event.conversationId(), event.assistantMessageId(), false);
    }

    /** 真人消息提交后自动翻译。 */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onHumanMessage(HumanMessageCreated event) {
        schedule(event.tenantId(), event.conversationId(), event.messageId(), false);
    }

    /**
     * 手动/自动调度翻译。
     *
     * @param tenantId       租户
     * @param conversationId 会话
     * @param messageId      消息
     * @param force          忽略自动翻译开关
     */
    public void schedule(long tenantId, long conversationId, long messageId, boolean force) {
        executor.execute(() -> {
            TenantContext.set(tenantId);
            try {
                translate(tenantId, conversationId, messageId, force);
            } catch (Exception ex) {
                log.warn("[CHAT TRANSLATION] message={} err={}", messageId, ex.getMessage());
            } finally {
                TenantContext.clear();
            }
        });
    }

    /**
     * 读取消息的全部译文。
     *
     * @param messageIds 消息 ID
     * @return 按消息分组
     */
    public List<MessageTranslationPO> translations(List<Long> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return List.of();
        }
        return translationMapper.selectList(new QueryWrapper<MessageTranslationPO>()
                .in("message_id", messageIds));
    }

    public MessageTranslationView toView(MessageTranslationPO po) {
        return new MessageTranslationView(po.getTargetLanguage(), po.getContent(), po.getStatus(),
                po.getEngine(), po.getErrorMessage());
    }

    private void translate(long tenantId, long conversationId, long messageId, boolean force) {
        ConversationPO conversation = conversationMapper.selectById(conversationId);
        MessagePO message = messageMapper.selectById(messageId);
        if (conversation == null || message == null || message.getContent() == null
                || message.getContent().isBlank()) {
            return;
        }
        if (!force && Boolean.FALSE.equals(conversation.getAutoTranslate())) {
            return;
        }
        LanguagePair pair = pair(conversation, message);
        if (pair == null || pair.source().equalsIgnoreCase(pair.target())) {
            return;
        }
        MessageTranslationPO existing = translationMapper.selectOne(
                new QueryWrapper<MessageTranslationPO>()
                        .eq("message_id", messageId)
                        .eq("target_language", pair.target()));
        if (existing != null && READY.equals(existing.getStatus())) {
            return;
        }
        MessageTranslationPO row = existing == null ? new MessageTranslationPO() : existing;
        row.setTenantId(tenantId);
        row.setConversationId(conversationId);
        row.setMessageId(messageId);
        row.setSourceLanguage(pair.source());
        row.setTargetLanguage(pair.target());
        row.setContent(row.getContent() == null ? "" : row.getContent());
        row.setStatus(PENDING);
        row.setUpdatedAt(OffsetDateTime.now());
        if (row.getId() == null) {
            translationMapper.insert(row);
        } else {
            translationMapper.updateById(row);
        }
        try {
            ChatTranslationClient.Result result = client.translate(
                    message.getContent(), pair.source(), pair.target());
            row.setContent(result.text());
            row.setStatus(READY);
            row.setEngine(result.engine());
            row.setErrorMessage(null);
            row.setUpdatedAt(OffsetDateTime.now());
            translationMapper.updateById(row);
            eventService.append(tenantId, conversationId, null, "message.translation",
                    "translation", messageId, java.util.Map.of(
                            "targetLanguage", pair.target(), "status", READY));
        } catch (Exception ex) {
            row.setStatus(FAILED);
            row.setErrorMessage(truncate(ex.getMessage()));
            row.setUpdatedAt(OffsetDateTime.now());
            translationMapper.updateById(row);
            log.warn("[CHAT TRANSLATION] failed message={} {}->{} err={}",
                    messageId, pair.source(), pair.target(), ex.getMessage());
            eventService.append(tenantId, conversationId, null, "message.translation",
                    "translation", messageId, java.util.Map.of(
                            "targetLanguage", pair.target(), "status", FAILED));
        }
    }

    private LanguagePair pair(ConversationPO conversation, MessagePO message) {
        String source = message.getLanguage();
        if (source == null || source.isBlank()) {
            source = "zh-CN";
        }
        String target;
        if ("BOT".equals(conversation.getKind())) {
            boolean bot = message.getSenderParticipantId() != null
                    && message.getSenderParticipantId().equals(conversation.getBotParticipantId());
            if (bot) {
                target = userLanguage(conversation.getOwnerUserId());
            } else {
                AgentProfilePO profile = agentProfileMapper.selectOne(
                        new QueryWrapper<AgentProfilePO>()
                                .eq("tenant_id", conversation.getTenantId())
                                .eq("participant_id", conversation.getBotParticipantId()));
                target = profile == null || profile.getNativeLanguage() == null
                        ? "en-US" : profile.getNativeLanguage();
            }
        } else {
            boolean owner = message.getSenderParticipantId() != null
                    && message.getSenderParticipantId().equals(conversation.getHumanParticipantId());
            target = owner ? userLanguage(conversation.getPeerUserId())
                    : userLanguage(conversation.getOwnerUserId());
        }
        return new LanguagePair(source, target);
    }

    private String userLanguage(Long userId) {
        if (userId == null) {
            return "zh-CN";
        }
        UserPreferencePO pref = preferenceMapper.selectOne(new QueryWrapper<UserPreferencePO>()
                .eq("tenant_id", TenantContext.getTenantId())
                .eq("user_id", userId));
        return pref == null || pref.getNativeLanguage() == null
                ? "zh-CN" : pref.getNativeLanguage();
    }

    private String truncate(String value) {
        if (value == null) {
            return "翻译失败";
        }
        return value.length() > 480 ? value.substring(0, 480) : value;
    }

    private record LanguagePair(String source, String target) {
    }
}
