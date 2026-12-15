/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.maas.chat.adapter.web.dto.ChatPreferenceView;
import com.maas.chat.adapter.web.dto.TurnRequest;
import com.maas.chat.adapter.web.dto.TurnResponse;
import com.maas.chat.app.port.ChatEvent;
import com.maas.chat.app.port.ChatLlmClient;
import com.maas.chat.app.port.ChatLlmException;
import com.maas.chat.app.port.ChatLlmMessage;
import com.maas.chat.app.port.BotReplyCompleted;
import com.maas.chat.app.port.ChatLlmOptions;
import com.maas.chat.app.port.UserTurnCreated;
import com.maas.chat.app.port.ChatLlmResult;
import com.maas.chat.app.support.ChatPromptBuilder;
import com.maas.chat.app.support.ChatLanguageDetector;
import com.maas.chat.app.support.ChatLanguagePolicy;
import com.maas.chat.app.support.ChatStylePolicy;
import com.maas.chat.infrastructure.persistence.mapper.AttachmentMapper;
import com.maas.chat.infrastructure.persistence.mapper.ConversationMapper;
import com.maas.chat.infrastructure.persistence.mapper.MessageMapper;
import com.maas.chat.infrastructure.persistence.mapper.TurnMapper;
import com.maas.chat.infrastructure.persistence.po.AgentProfilePO;
import com.maas.chat.infrastructure.persistence.po.AttachmentPO;
import com.maas.chat.infrastructure.persistence.po.ConversationPO;
import com.maas.chat.infrastructure.persistence.po.MessagePO;
import com.maas.chat.infrastructure.persistence.po.TurnPO;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 文本 turn 的提交与异步编排。 */
@Service
public class ChatTurnService {

    private static final Logger log = LoggerFactory.getLogger(ChatTurnService.class);

    private final ConversationMapper conversationMapper;
    private final MessageMapper messageMapper;
    private final TurnMapper turnMapper;
    private final AttachmentMapper attachmentMapper;
    private final ChatParticipantService participantService;
    private final ChatEventService eventService;
    private final ChatLlmClient llmClient;
    private final ChatModelProfileService modelProfileService;
    private final ChatPreferenceService preferenceService;
    private final ChatSpeechService speechService;
    private final ChatAttachmentService attachmentService;
    private final TransactionTemplate transactionTemplate;
    private final ThreadPoolTaskExecutor executor;
    private final int maxContextMessages;
    private final int staleMinutes;
    private final ApplicationEventPublisher eventPublisher;

    public ChatTurnService(ConversationMapper conversationMapper,
                           MessageMapper messageMapper,
                           TurnMapper turnMapper,
                           AttachmentMapper attachmentMapper,
                           ChatParticipantService participantService,
                           ChatEventService eventService,
                           ChatLlmClient llmClient,
                           ChatModelProfileService modelProfileService,
                           ChatPreferenceService preferenceService,
                           ChatSpeechService speechService,
                           ChatAttachmentService attachmentService,
                           TransactionTemplate transactionTemplate,
                           @Qualifier("chatTurnExecutor") ThreadPoolTaskExecutor executor,
                           @Value("${maas.chat.max-context-messages:20}") int maxContextMessages,
                           @Value("${maas.chat.turn.stale-minutes:5}") int staleMinutes,
                           ApplicationEventPublisher eventPublisher) {
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.turnMapper = turnMapper;
        this.attachmentMapper = attachmentMapper;
        this.participantService = participantService;
        this.eventService = eventService;
        this.llmClient = llmClient;
        this.modelProfileService = modelProfileService;
        this.preferenceService = preferenceService;
        this.speechService = speechService;
        this.attachmentService = attachmentService;
        this.transactionTemplate = transactionTemplate;
        this.executor = executor;
        this.maxContextMessages = maxContextMessages;
        this.staleMinutes = staleMinutes;
        this.eventPublisher = eventPublisher;
    }

    /** 服务重启后清理无法继续的内存 turn。 */
    @EventListener(ApplicationReadyEvent.class)
    public void recoverOrphanedTurnsOnStartup() {
        recoverTurns(null);
    }

    /** 定时清理长时间无进展的 turn，避免永久阻塞会话。 */
    @Scheduled(fixedDelay = 30_000, initialDelay = 30_000)
    public void recoverStaleTurns() {
        recoverTurns(OffsetDateTime.now().minusMinutes(Math.max(1, staleMinutes)));
    }

    private void recoverTurns(OffsetDateTime cutoff) {
        QueryWrapper<TurnPO> query = new QueryWrapper<TurnPO>()
                .in("status", "accepted", "running")
                .orderByAsc("updated_at")
                .last("LIMIT 50");
        if (cutoff != null) {
            query.lt("updated_at", cutoff);
        }
        for (TurnPO turn : turnMapper.selectList(query)) {
            TurnPO latest = turnMapper.selectById(turn.getId());
            if (latest == null || !("accepted".equals(latest.getStatus())
                    || "running".equals(latest.getStatus()))) {
                continue;
            }
            log.warn("[CHAT TURN] recover orphan turn={} conversation={} status={}",
                    latest.getId(), latest.getConversationId(), latest.getStatus());
            fail(latest.getTenantId(), latest.getConversationId(), latest.getId(),
                    latest.getUserMessageId(), latest.getAssistantMessageId(),
                    "CHAT_TURN_ORPHANED", "上次回复因服务中断未完成，请重试", true);
        }
    }

    /**
     * 提交一轮文本对话。
     *
     * @param tenantId       租户 ID
     * @param userId         用户 ID
     * @param conversationId 会话 ID
     * @param request        请求
     * @return 202 响应
     */
    public TurnResponse submit(long tenantId, long userId, long conversationId, TurnRequest request) {
        return submit(tenantId, userId, conversationId, request, false, null);
    }

    /**
     * 提交一轮对话（可带原始语音附件）。
     *
     * @param tenantId          租户 ID
     * @param userId            用户 ID
     * @param conversationId    会话 ID
     * @param request           文本请求
     * @param voiceReply        是否请求语音回复
     * @param audioAttachmentId 原始语音附件 ID（可空）
     * @return 202 响应
     */
    public TurnResponse submit(long tenantId, long userId, long conversationId, TurnRequest request,
                               boolean voiceReply, Long audioAttachmentId) {
        TurnResponse response = transactionTemplate.execute(status ->
                submitInTransaction(tenantId, userId, conversationId, request, voiceReply,
                        audioAttachmentId, null, null));
        if (response == null) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "提交失败");
        }
        return dispatch(tenantId, userId, conversationId, response, voiceReply);
    }

    /**
     * 重试失败的 assistant 回复：复用原 user 消息，不重复用户消息。
     *
     * @param tenantId 租户
     * @param userId 用户
     * @param conversationId 会话
     * @param assistantMessageId 失败消息
     * @return 新 turn
     */
    public TurnResponse retry(long tenantId, long userId, long conversationId,
                              long assistantMessageId) {
        TurnResponse response = transactionTemplate.execute(status -> {
            ConversationPO conversation = conversationMapper.selectForUpdate(conversationId, tenantId);
            if (conversation == null || !conversation.getOwnerUserId().equals(userId)) {
                throw new BizException(ErrorCode.NOT_FOUND, "会话不存在");
            }
            MessagePO failed = messageMapper.selectById(assistantMessageId);
            if (failed == null || !"assistant".equals(failed.getRole())
                    || !"failed".equals(failed.getStatus())) {
                throw new BizException(ErrorCode.INVALID_PARAM, "只能重试失败的回复");
            }
            TurnPO oldTurn = turnMapper.selectOne(new QueryWrapper<TurnPO>()
                    .eq("conversation_id", conversationId)
                    .eq("assistant_message_id", assistantMessageId)
                    .last("LIMIT 1"));
            if (oldTurn == null) {
                throw new BizException(ErrorCode.NOT_FOUND, "找不到原对话轮次");
            }
            Long active = turnMapper.selectCount(new QueryWrapper<TurnPO>()
                    .eq("tenant_id", tenantId)
                    .eq("conversation_id", conversationId)
                    .in("status", "accepted", "running"));
            if (active != null && active > 0) {
                throw new BizException(ErrorCode.CHAT_TURN_BUSY);
            }
            AgentProfilePO profile = participantService.requireProfile(tenantId,
                    conversation.getBotParticipantId());
            failed.setDeliveryStatus("discarded");
            messageMapper.updateById(failed);
            Long assistantSeq = conversationMapper.nextMessageSeq(conversationId, tenantId);
            MessagePO assistant = message(tenantId, conversationId, assistantSeq,
                    conversation.getBotParticipantId(), "assistant", "", "streaming",
                    profile.getNativeLanguage() == null ? "en-US" : profile.getNativeLanguage());
            messageMapper.insert(assistant);
            TurnPO turn = new TurnPO();
            turn.setTenantId(tenantId);
            turn.setConversationId(conversationId);
            turn.setUserMessageId(oldTurn.getUserMessageId());
            turn.setAssistantMessageId(assistant.getId());
            turn.setStatus("accepted");
            turn.setStage("llm");
            turn.setInputType("text");
            turn.setVoiceReply(false);
            turn.setAttempt((oldTurn.getAttempt() == null ? 0 : oldTurn.getAttempt()) + 1);
            turn.setClientMsgId("retry-" + oldTurn.getId());
            turn.setVersion(0);
            turnMapper.insert(turn);
            Map<String, Object> data = new HashMap<>();
            data.put("inputType", "text");
            data.put("userMessageId", oldTurn.getUserMessageId());
            data.put("requestedVoice", false);
            data.put("requestedImage", false);
            data.put("attempt", turn.getAttempt());
            data.put("retryOf", oldTurn.getId());
            eventService.append(tenantId, conversationId, turn.getId(), "turn.accepted",
                    "llm", oldTurn.getUserMessageId(), data);
            return new TurnResponse(turn.getId(), oldTurn.getUserMessageId(), assistant.getId());
        });
        if (response == null) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "重试失败");
        }
        return dispatch(tenantId, userId, conversationId, response, false);
    }

    /**
     * 提交托管代答的用户消息（消息标记 AI/托管）。
     *
     * @param tenantId       租户 ID
     * @param userId         用户 ID
     * @param conversationId 会话 ID
     * @param content        文本
     * @param clientMsgId    幂等 ID
     * @param delegationId   托管 ID
     * @param delegationVersion 托管版本
     * @return 202 响应
     */
    public TurnResponse submitDelegated(long tenantId, long userId, long conversationId,
                                        String content, String clientMsgId, long delegationId,
                                        int delegationVersion) {
        TurnResponse response = transactionTemplate.execute(status ->
                submitInTransaction(tenantId, userId, conversationId,
                        new TurnRequest(content, clientMsgId, "zh-CN"), false, null,
                        delegationId, delegationVersion));
        if (response == null) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "提交失败");
        }
        return dispatch(tenantId, userId, conversationId, response, false);
    }

    /**
     * 发送 AI 代写草稿（草稿转普通用户消息）。
     *
     * @param tenantId          租户 ID
     * @param userId            用户 ID
     * @param conversationId    会话 ID
     * @param draftMessageId    草稿消息 ID
     * @return 202 响应
     */
    public TurnResponse submitDraft(long tenantId, long userId, long conversationId,
                                    long draftMessageId) {
        TurnResponse response = transactionTemplate.execute(status ->
                submitDraftInTransaction(tenantId, userId, conversationId, draftMessageId));
        if (response == null) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "草稿发送失败");
        }
        return dispatch(tenantId, userId, conversationId, response, false);
    }

    private TurnResponse dispatch(long tenantId, long userId, long conversationId,
                                  TurnResponse response, boolean voiceReply) {
        ConversationPO conversation = conversationMapper.selectById(conversationId);
        if (conversation == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "会话不存在");
        }
        AgentProfilePO profile = participantService.requireProfile(tenantId,
                conversation.getBotParticipantId());
        ChatLlmOptions options;
        try {
            options = modelProfileService.resolve(tenantId, profile);
        } catch (RuntimeException ex) {
            fail(tenantId, conversationId, response.turnId(), response.userMessageId(),
                    response.assistantMessageId(), "CHAT_LLM_NOT_CONFIGURED",
                    ex.getMessage(), false);
            throw ex;
        }
        try {
            executor.execute(() -> runTurn(tenantId, userId, conversationId, response.turnId(),
                    response.userMessageId(), response.assistantMessageId(),
                    styledPrompt(profile, preferenceService.get(tenantId, userId)), voiceReply,
                    profile.getVoiceId(), profile.getSecondaryVoiceId(),
                    profile.getNativeLanguage(),
                    profile.getSpeechSpeed(), options, profile.getMaxReplyChars(),
                    Boolean.TRUE.equals(profile.getAllowTables()), profile.getLanguagePolicy()));
        } catch (RuntimeException ex) {
            log.error("[CHAT TURN] dispatch failed turn={}", response.turnId(), ex);
            fail(tenantId, conversationId, response.turnId(), response.userMessageId(),
                    response.assistantMessageId(), "CHAT_INTERNAL_ERROR", "对话任务派发失败", false);
        }
        return response;
    }

    private TurnResponse submitInTransaction(long tenantId, long userId, long conversationId,
                                             TurnRequest request, boolean voiceReply,
                                             Long audioAttachmentId, Long delegationId,
                                             Integer delegationVersion) {
        ConversationPO conversation = conversationMapper.selectForUpdate(conversationId, tenantId);
        if (conversation == null || !conversation.getOwnerUserId().equals(userId)) {
            throw new BizException(ErrorCode.NOT_FOUND, "会话不存在");
        }
        Long active = turnMapper.selectCount(new QueryWrapper<TurnPO>()
                .eq("tenant_id", tenantId)
                .eq("conversation_id", conversationId)
                .in("status", "accepted", "running"));
        if (active != null && active > 0) {
            throw new BizException(ErrorCode.CHAT_TURN_BUSY);
        }
        String content = request.content().trim();
        AgentProfilePO profile = participantService.requireProfile(tenantId,
                conversation.getBotParticipantId());
        String requestedLanguage = request.language() == null
                ? "" : request.language().trim();
        String userLanguage = requestedLanguage.isBlank() || "auto".equalsIgnoreCase(requestedLanguage)
                ? ChatLanguageDetector.detect(content, "zh-CN") : requestedLanguage;
        String assistantLanguage = profile.getNativeLanguage() == null
                ? "zh-CN" : profile.getNativeLanguage();
        Long userSeq = conversationMapper.nextMessageSeq(conversationId, tenantId);
        MessagePO userMessage = message(tenantId, conversationId, userSeq,
                conversation.getHumanParticipantId(), "user", content, "completed", userLanguage);
        if (delegationId != null) {
            userMessage.setGeneratedBy("AI");
            userMessage.setDelegationId(delegationId);
            userMessage.setDelegationVersion(delegationVersion);
            userMessage.setApprovalMode("AUTO");
        }
        messageMapper.insert(userMessage);

        Long assistantSeq = conversationMapper.nextMessageSeq(conversationId, tenantId);
        MessagePO assistantMessage = message(tenantId, conversationId, assistantSeq,
                conversation.getBotParticipantId(), "assistant", "", "streaming", assistantLanguage);
        messageMapper.insert(assistantMessage);

        TurnPO turn = new TurnPO();
        turn.setTenantId(tenantId);
        turn.setConversationId(conversationId);
        turn.setUserMessageId(userMessage.getId());
        turn.setAssistantMessageId(assistantMessage.getId());
        turn.setStatus("accepted");
        turn.setStage("llm");
        turn.setInputType(audioAttachmentId == null ? "text" : "voice");
        turn.setVoiceReply(voiceReply);
        turn.setAttempt(0);
        turn.setClientMsgId(request.clientMsgId());
        turn.setVersion(0);
        turnMapper.insert(turn);
        if (audioAttachmentId != null) {
            AttachmentPO attachment = attachmentMapper.selectById(audioAttachmentId);
            if (attachment != null && attachment.getTenantId().equals(tenantId)
                    && attachment.getConversationId().equals(conversationId)) {
                attachment.setMessageId(userMessage.getId());
                attachmentMapper.updateById(attachment);
            }
        }

        Map<String, Object> data = new HashMap<>();
        data.put("inputType", audioAttachmentId == null ? "text" : "voice");
        data.put("userMessageId", userMessage.getId());
        data.put("requestedVoice", voiceReply);
        data.put("requestedImage", false);
        data.put("attempt", 0);
        eventService.append(tenantId, conversationId, turn.getId(), "turn.accepted",
                "llm", userMessage.getId(), data);
        eventPublisher.publishEvent(new UserTurnCreated(tenantId, conversationId,
                userMessage.getId(), userMessage.getSenderParticipantId()));
        return new TurnResponse(turn.getId(), userMessage.getId(), assistantMessage.getId());
    }

    private TurnResponse submitDraftInTransaction(long tenantId, long userId, long conversationId,
                                                   long draftMessageId) {
        ConversationPO conversation = conversationMapper.selectForUpdate(conversationId, tenantId);
        if (conversation == null || !conversation.getOwnerUserId().equals(userId)) {
            throw new BizException(ErrorCode.NOT_FOUND, "会话不存在");
        }
        Long active = turnMapper.selectCount(new QueryWrapper<TurnPO>()
                .eq("tenant_id", tenantId)
                .eq("conversation_id", conversationId)
                .in("status", "accepted", "running"));
        if (active != null && active > 0) {
            throw new BizException(ErrorCode.CHAT_TURN_BUSY);
        }
        MessagePO userMessage = messageMapper.selectOne(new QueryWrapper<MessagePO>()
                .eq("tenant_id", tenantId)
                .eq("conversation_id", conversationId)
                .eq("id", draftMessageId)
                .eq("deleted", 0));
        if (userMessage == null || !"draft".equals(userMessage.getDeliveryStatus())) {
            throw new BizException(ErrorCode.NOT_FOUND, "草稿不存在或已处理");
        }
        if (userMessage.getDraftExpiresAt() != null
                && userMessage.getDraftExpiresAt().isBefore(OffsetDateTime.now())) {
            userMessage.setDeliveryStatus("discarded");
            messageMapper.updateById(userMessage);
            throw new BizException(ErrorCode.INVALID_PARAM, "草稿已过期");
        }
        userMessage.setDeliveryStatus("sent");
        userMessage.setApprovedBy(userId);
        userMessage.setApprovedAt(OffsetDateTime.now());
        messageMapper.updateById(userMessage);

        AgentProfilePO draftProfile = participantService.requireProfile(tenantId,
                conversation.getBotParticipantId());
        String assistantLanguage = draftProfile.getNativeLanguage() == null
                ? "zh-CN" : draftProfile.getNativeLanguage();
        Long assistantSeq = conversationMapper.nextMessageSeq(conversationId, tenantId);
        MessagePO assistantMessage = message(tenantId, conversationId, assistantSeq,
                conversation.getBotParticipantId(), "assistant", "", "streaming", assistantLanguage);
        messageMapper.insert(assistantMessage);

        TurnPO turn = new TurnPO();
        turn.setTenantId(tenantId);
        turn.setConversationId(conversationId);
        turn.setUserMessageId(userMessage.getId());
        turn.setAssistantMessageId(assistantMessage.getId());
        turn.setStatus("accepted");
        turn.setStage("llm");
        turn.setInputType("text");
        turn.setVoiceReply(false);
        turn.setAttempt(0);
        turn.setClientMsgId("draft-" + draftMessageId);
        turn.setVersion(0);
        turnMapper.insert(turn);

        Map<String, Object> data = new HashMap<>();
        data.put("inputType", "text");
        data.put("userMessageId", userMessage.getId());
        data.put("requestedVoice", false);
        data.put("requestedImage", false);
        data.put("attempt", 0);
        eventService.append(tenantId, conversationId, turn.getId(), "turn.accepted",
                "llm", userMessage.getId(), data);
        return new TurnResponse(turn.getId(), userMessage.getId(), assistantMessage.getId());
    }

    private void runTurn(long tenantId, long userId, long conversationId, long turnId,
                         long userMessageId, long assistantMessageId, String systemPrompt,
                         boolean voiceReply, String voiceId, String secondaryVoiceId,
                         String assistantLanguage, BigDecimal speechSpeed,
                         ChatLlmOptions options, Integer maxReplyChars, boolean allowTables,
                         String languagePolicyJson) {
        TenantContext.set(tenantId);
        try {
            start(tenantId, conversationId, turnId);
            List<ChatLlmMessage> prompt = ChatPromptBuilder.build(systemPrompt,
                    recentMessages(tenantId, conversationId));
            StringBuilder answer = new StringBuilder();
            ChatLlmResult result = streamWithRetry(tenantId, conversationId, turnId,
                    assistantMessageId, prompt, options, answer);
            String content = ChatStylePolicy.cleanBotReply(answer.toString(),
                    maxReplyChars == null ? 300 : maxReplyChars, allowTables);
            ChatLanguagePolicy.Policy policy = ChatLanguagePolicy.parse(languagePolicyJson);
            if (ChatLanguagePolicy.violates(content, policy)) {
                String repaired = repairLanguage(policy, content, options);
                if (repaired != null && !ChatLanguagePolicy.violates(repaired, policy)) {
                    content = repaired;
                } else {
                    log.warn("[CHAT TURN] language policy still violated turn={}", turnId);
                    eventService.append(tenantId, conversationId, turnId, "turn.warning",
                            "llm", assistantMessageId, Map.of(
                                    "code", "LANGUAGE_POLICY_VIOLATION",
                                    "message", "AI 回复语言偏离设定，已保留原文"));
                }
            }
            String contentLanguage = ChatLanguageDetector.detect(content, assistantLanguage);
            completeText(tenantId, conversationId, turnId, assistantMessageId,
                    content, contentLanguage, result, voiceReply);
            if (voiceReply) {
                synthesizeVoice(tenantId, userId, conversationId, turnId, assistantMessageId,
                        content, contentLanguage, voiceId, secondaryVoiceId, speechSpeed);
            }
        } catch (ChatLlmException ex) {
            String code = ex.isNotConfigured() ? "CHAT_LLM_NOT_CONFIGURED" : "CHAT_PROVIDER_ERROR";
            fail(tenantId, conversationId, turnId, userMessageId, assistantMessageId,
                    code, ex.getMessage(), false);
        } catch (Exception ex) {
            log.error("[CHAT TURN] failed turn={}", turnId, ex);
            fail(tenantId, conversationId, turnId, userMessageId, assistantMessageId,
                    "CHAT_INTERNAL_ERROR", "对话生成失败", true);
        } finally {
            TenantContext.clear();
        }
    }

    private ChatLlmResult streamWithRetry(long tenantId, long conversationId, long turnId,
                                          long assistantMessageId, List<ChatLlmMessage> prompt,
                                          ChatLlmOptions options, StringBuilder answer) {
        RuntimeException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            if (attempt > 0) {
                answer.setLength(0);
                eventService.publishEphemeral(new ChatEvent(null, null, "message.reset",
                        conversationId, turnId, assistantMessageId, "llm", OffsetDateTime.now(),
                        Map.of("messageId", assistantMessageId, "attempt", attempt,
                                "reason", "连接中断，正在重新生成")));
                eventService.publishEphemeral(new ChatEvent(null, null, "turn.retrying",
                        conversationId, turnId, assistantMessageId, "llm", OffsetDateTime.now(),
                        Map.of("attempt", attempt + 1, "maxAttempts", 3)));
                sleep(500L * (1L << (attempt - 1)));
            }
            try {
                return llmClient.stream(prompt, options, delta -> {
                    int offset = answer.length();
                    answer.append(delta);
                    eventService.publishEphemeral(new ChatEvent(null, null, "message.delta",
                            conversationId, turnId, assistantMessageId, "llm",
                            OffsetDateTime.now(), Map.of("messageId", assistantMessageId,
                                    "offset", offset, "delta", delta)));
                });
            } catch (ChatLlmException ex) {
                last = ex;
                if (!isRetryable(ex) || attempt == 2) {
                    throw ex;
                }
                log.warn("[CHAT TURN] retrying turn={} attempt={} err={}",
                        turnId, attempt + 1, ex.getMessage());
            }
        }
        throw last == null ? new ChatLlmException("对话模型调用失败") : last;
    }

    private boolean isRetryable(ChatLlmException ex) {
        if (ex.isNotConfigured()) {
            return false;
        }
        String message = ex.getMessage() == null ? "" : ex.getMessage().toLowerCase();
        return message.contains("reset") || message.contains("timed out")
                || message.contains("connection") || message.contains("http 429")
                || message.contains("http 500") || message.contains("http 502")
                || message.contains("http 503") || message.contains("http 504");
    }

    private void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ChatLlmException("对话模型调用被中断", ex);
        }
    }

    private String styledPrompt(AgentProfilePO profile, ChatPreferenceView prefs) {
        int max = profile.getMaxReplyChars() == null ? 300 : profile.getMaxReplyChars();
        String prompt = profile.getSystemPrompt() + ChatStylePolicy.botSuffix(max,
                Boolean.TRUE.equals(profile.getAllowTables()));
        if (profile.getRoleSpec() != null && !profile.getRoleSpec().isBlank()) {
            prompt += "\n\nStructured role spec (authoritative):\n" + profile.getRoleSpec();
        }
        ChatLanguagePolicy.Policy policy = ChatLanguagePolicy.parse(profile.getLanguagePolicy());
        prompt += ChatLanguagePolicy.prompt(policy);
        prompt += "\n\nSpeaker contract: history role=user is the Chinese user; "
                + "history role=assistant is you. Do not treat the user's examples or stories "
                + "as your own experience. Do not continue or impersonate the user.";
        String persona = prefs.userPersona();
        if (persona != null && !persona.isBlank()) {
            prompt += "\n\n对话者人设：" + persona + "。对话者母语="
                    + prefs.nativeLanguage() + "，第二语言=" + prefs.secondaryLanguage() + "。";
        }
        return prompt;
    }

    private String repairLanguage(ChatLanguagePolicy.Policy policy, String content,
                                  ChatLlmOptions options) {
        try {
            List<ChatLlmMessage> messages = List.of(
                    new ChatLlmMessage("system", "You are a strict language editor. "
                            + "Return only the rewritten reply."),
                    new ChatLlmMessage("user", ChatLanguagePolicy.repairPrompt(policy, content)));
            StringBuilder repaired = new StringBuilder();
            llmClient.stream(messages, options, repaired::append);
            return ChatStylePolicy.cleanBotReply(repaired.toString(), 300, false);
        } catch (Exception ex) {
            log.warn("[CHAT TURN] language repair failed: {}", ex.getMessage());
            return null;
        }
    }

    private void start(long tenantId, long conversationId, long turnId) {
        transactionTemplate.executeWithoutResult(status -> {
            TurnPO turn = turnMapper.selectById(turnId);
            if (turn == null) {
                return;
            }
            turn.setStatus("running");
            turn.setStage("llm");
            turn.setStartedAt(OffsetDateTime.now());
            turnMapper.updateById(turn);
            Map<String, Object> data = new HashMap<>();
            data.put("stage", "llm");
            data.put("status", "running");
            data.put("attempt", turn.getAttempt());
            eventService.append(tenantId, conversationId, turnId, "stage.changed",
                    "llm", null, data);
        });
    }

    private void completeText(long tenantId, long conversationId, long turnId,
                              long assistantMessageId, String content, String contentLanguage,
                              ChatLlmResult result, boolean voiceReply) {
        transactionTemplate.executeWithoutResult(status -> {
            MessagePO message = messageMapper.selectById(assistantMessageId);
            if (message != null) {
                message.setContent(content);
                message.setLanguage(contentLanguage);
                message.setStatus("completed");
                message.setModel(result.model());
                message.setPromptTokens(result.promptTokens());
                message.setCompletionTokens(result.completionTokens());
                message.setLatencyMs(result.latencyMs());
                message.setSuccess(true);
                messageMapper.updateById(message);
            }
            TurnPO turn = turnMapper.selectById(turnId);
            if (turn != null) {
                turn.setStatus(voiceReply ? "tts_queued" : "completed");
                turn.setStage(voiceReply ? "tts" : "done");
                turn.setFinishedAt(voiceReply ? null : OffsetDateTime.now());
                turnMapper.updateById(turn);
            }
            Map<String, Object> messageData = new HashMap<>();
            messageData.put("messageId", assistantMessageId);
            messageData.put("role", "assistant");
            messageData.put("finishReason", "stop");
            messageData.put("contentLength", content.length());
            messageData.put("promptTokens", result.promptTokens());
            messageData.put("completionTokens", result.completionTokens());
            eventService.append(tenantId, conversationId, turnId, "message.completed",
                    "llm", assistantMessageId, messageData);
            eventPublisher.publishEvent(new BotReplyCompleted(tenantId, conversationId,
                    assistantMessageId));
            if (voiceReply) {
                Map<String, Object> stageData = new HashMap<>();
                stageData.put("stage", "tts");
                stageData.put("status", "queued");
                stageData.put("attempt", 0);
                eventService.append(tenantId, conversationId, turnId, "stage.changed",
                        "tts", assistantMessageId, stageData);
            } else {
                Map<String, Object> turnData = new HashMap<>();
                turnData.put("assistantMessageId", assistantMessageId);
                turnData.put("mediaJobIds", List.of());
                turnData.put("degraded", false);
                eventService.append(tenantId, conversationId, turnId, "turn.completed",
                        null, assistantMessageId, turnData);
            }
        });
    }

    private void synthesizeVoice(long tenantId, long userId, long conversationId, long turnId,
                                 long assistantMessageId, String content, String contentLanguage,
                                 String voiceId, String secondaryVoiceId, BigDecimal speechSpeed) {
        try {
            String voice = voiceFor(contentLanguage, voiceId, secondaryVoiceId);
            BigDecimal speed = speechSpeed == null ? BigDecimal.ONE : speechSpeed;
            List<ChatSpeechService.TtsAudio> audios = speechService.synthesize(
                    content, voice, speed, tenantId, userId, assistantMessageId);
            if (audios.isEmpty()) {
                markPartial(tenantId, conversationId, turnId, assistantMessageId);
                return;
            }
            List<Long> mediaJobIds = new ArrayList<>();
            List<Map<String, Object>> mediaEvents = new ArrayList<>();
            for (ChatSpeechService.TtsAudio audio : audios) {
                long speechJobId = audio.jobId();
                AttachmentPO attachment = attachmentService.storeTts(tenantId, conversationId,
                        assistantMessageId, speechJobId, audio.bytes(), audio.index());
                mediaJobIds.add(speechJobId);
                Map<String, Object> data = new HashMap<>();
                data.put("kind", "tts");
                data.put("mediaJobId", speechJobId);
                data.put("attachmentId", attachment.getId());
                data.put("durationMs", (int) audio.durationMs());
                data.put("format", "wav");
                data.put("bytes", audio.bytes().length);
                mediaEvents.add(data);
            }
            transactionTemplate.executeWithoutResult(status -> {
                TurnPO turn = turnMapper.selectById(turnId);
                if (turn != null) {
                    turn.setStatus("completed");
                    turn.setStage("done");
                    turn.setFinishedAt(OffsetDateTime.now());
                    turnMapper.updateById(turn);
                }
                for (Map<String, Object> data : mediaEvents) {
                    eventService.append(tenantId, conversationId, turnId, "media.completed",
                            "tts", assistantMessageId, data);
                }
                Map<String, Object> turnData = new HashMap<>();
                turnData.put("assistantMessageId", assistantMessageId);
                turnData.put("mediaJobIds", mediaJobIds);
                turnData.put("degraded", false);
                eventService.append(tenantId, conversationId, turnId, "turn.completed",
                        null, assistantMessageId, turnData);
            });
        } catch (Exception ex) {
            log.warn("[CHAT TTS] failed turn={}: {}", turnId, ex.getMessage());
            markPartial(tenantId, conversationId, turnId, assistantMessageId);
        }
    }

    private void markPartial(long tenantId, long conversationId, long turnId, long assistantMessageId) {
        transactionTemplate.executeWithoutResult(status -> {
            TurnPO turn = turnMapper.selectById(turnId);
            if (turn != null) {
                turn.setStatus("partial");
                turn.setStage("tts");
                turnMapper.updateById(turn);
            }
            Map<String, Object> data = new HashMap<>();
            data.put("assistantMessageId", assistantMessageId);
            data.put("failedStages", List.of("tts"));
            data.put("mediaJobIds", List.of());
            eventService.append(tenantId, conversationId, turnId, "turn.partial",
                    "tts", assistantMessageId, data);
        });
    }

    private void fail(long tenantId, long conversationId, long turnId, long userMessageId,
                      long assistantMessageId, String code, String message, boolean retryable) {
        transactionTemplate.executeWithoutResult(status -> {
            MessagePO assistant = messageMapper.selectById(assistantMessageId);
            if (assistant != null) {
                assistant.setStatus("failed");
                assistant.setSuccess(false);
                assistant.setErrorMessage(truncate(message));
                messageMapper.updateById(assistant);
            }
            TurnPO turn = turnMapper.selectById(turnId);
            if (turn != null) {
                turn.setStatus("failed");
                turn.setErrorCode(code);
                turn.setErrorMessage(truncate(message));
                turn.setFinishedAt(OffsetDateTime.now());
                turnMapper.updateById(turn);
            }
            Map<String, Object> data = new HashMap<>();
            data.put("code", code);
            data.put("message", message);
            data.put("retryable", retryable);
            data.put("failedStage", "llm");
            data.put("userMessageId", userMessageId);
            eventService.append(tenantId, conversationId, turnId, "turn.failed",
                    "llm", assistantMessageId, data);
        });
    }

    private List<MessagePO> recentMessages(long tenantId, long conversationId) {
        int limit = Math.max(2, Math.min(maxContextMessages, 100));
        List<MessagePO> rows = new ArrayList<>(messageMapper.selectList(
                new QueryWrapper<MessagePO>()
                        .eq("tenant_id", tenantId)
                        .eq("conversation_id", conversationId)
                        .eq("deleted", 0)
                        .orderByDesc("seq")
                        .last("LIMIT " + limit)));
        Collections.reverse(rows);
        return rows;
    }

    private MessagePO message(long tenantId, long conversationId, long seq, long senderId,
                              String role, String content, String status, String language) {
        MessagePO message = new MessagePO();
        message.setTenantId(tenantId);
        message.setConversationId(conversationId);
        message.setSeq(seq);
        message.setSenderParticipantId(senderId);
        message.setRole(role);
        message.setContent(content);
        message.setLanguage(language == null || language.isBlank() ? "zh-CN" : language);
        message.setStatus(status);
        message.setSuccess(true);
        message.setDeleted(0);
        message.setVersion(0);
        return message;
    }

    private String voiceFor(String language, String primaryVoice, String secondaryVoice) {
        if (language != null && language.startsWith("en") && secondaryVoice != null
                && !secondaryVoice.isBlank()) {
            return secondaryVoice;
        }
        return primaryVoice == null || primaryVoice.isBlank() ? "zf_001" : primaryVoice;
    }

    private String truncate(String value) {
        if (value == null) {
            return "对话生成失败";
        }
        return value.length() > 500 ? value.substring(0, 500) : value;
    }
}
