/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.chat.adapter.web.dto.ChatPreferenceView;
import com.maas.chat.adapter.web.dto.DelegationStartRequest;
import com.maas.chat.adapter.web.dto.DelegationView;
import com.maas.chat.app.port.ChatLlmClient;
import com.maas.chat.app.port.ChatLlmException;
import com.maas.chat.app.port.ChatLlmMessage;
import com.maas.chat.app.port.BotReplyCompleted;
import com.maas.chat.app.support.ChatStylePolicy;
import com.maas.chat.app.port.ChatLlmOptions;
import com.maas.chat.app.port.HumanMessageCreated;
import com.maas.chat.app.port.UserTurnCreated;
import com.maas.chat.infrastructure.persistence.mapper.ConversationMapper;
import com.maas.chat.infrastructure.persistence.mapper.DelegationMapper;
import com.maas.chat.infrastructure.persistence.mapper.MessageMapper;
import com.maas.chat.infrastructure.persistence.po.AttachmentPO;
import com.maas.chat.infrastructure.persistence.po.ConversationPO;
import com.maas.chat.infrastructure.persistence.po.DelegationPO;
import com.maas.chat.infrastructure.persistence.po.MessagePO;
import com.maas.chat.adapter.web.dto.TurnResponse;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 真人会话 AI 托管：授权、自动代答、通知与到期。 */
@Service
public class ChatDelegationService {

    private static final Logger log = LoggerFactory.getLogger(ChatDelegationService.class);
    private static final int MAX_CONTEXT = 10;

    private final DelegationMapper delegationMapper;
    private final ConversationMapper conversationMapper;
    private final MessageMapper messageMapper;
    private final ChatModelProfileService modelProfileService;
    private final ChatLlmClient llmClient;
    private final ChatSpeechService speechService;
    private final ChatAttachmentService attachmentService;
    private final ChatPreferenceService preferenceService;
    private final ChatEventService eventService;
    private final ChatTurnService turnService;
    private final ChatTranslationService translationService;
    private final ThreadPoolTaskExecutor executor;

    public ChatDelegationService(DelegationMapper delegationMapper,
                                 ConversationMapper conversationMapper,
                                 MessageMapper messageMapper,
                                 ChatModelProfileService modelProfileService,
                                 ChatLlmClient llmClient,
                                 ChatSpeechService speechService,
                                 ChatAttachmentService attachmentService,
                                 ChatPreferenceService preferenceService,
                                 ChatEventService eventService,
                                 ChatTurnService turnService,
                                 ChatTranslationService translationService,
                                 @Qualifier("chatTurnExecutor") ThreadPoolTaskExecutor executor) {
        this.delegationMapper = delegationMapper;
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.modelProfileService = modelProfileService;
        this.llmClient = llmClient;
        this.speechService = speechService;
        this.attachmentService = attachmentService;
        this.preferenceService = preferenceService;
        this.eventService = eventService;
        this.turnService = turnService;
        this.translationService = translationService;
        this.executor = executor;
    }

    /** 当前会话活跃托管。 */
    public DelegationView view(long tenantId, long userId, long conversationId) {
        ConversationPO conversation = requireConversation(tenantId, userId, conversationId);
        DelegationPO row = active(conversationId);
        if (row == null) {
            return null;
        }
        if (row.getExpiresAt().isBefore(OffsetDateTime.now())) {
            finish(row, "EXPIRED", "托管已到期");
            return null;
        }
        return view(row, userId, conversation.getKind());
    }

    /** 查询会话的托管历史（含已结束记录）。 */
    public List<DelegationView> history(long tenantId, long userId, long conversationId) {
        ConversationPO conversation = requireConversation(tenantId, userId, conversationId);
        List<DelegationPO> rows = delegationMapper.selectList(new QueryWrapper<DelegationPO>()
                .eq("tenant_id", tenantId)
                .eq("conversation_id", conversationId)
                .orderByAsc("started_at")
                .last("LIMIT 100"));
        List<DelegationView> result = new ArrayList<>(rows.size());
        for (DelegationPO row : rows) {
            result.add(view(row, userId, conversation.getKind()));
        }
        return result;
    }

    /** 开启托管。 */
    public DelegationView start(long tenantId, long userId, long conversationId,
                                DelegationStartRequest request) {
        ConversationPO conversation = requireConversation(tenantId, userId, conversationId);
        if (!"HUMAN".equals(conversation.getKind()) && !"BOT".equals(conversation.getKind())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "当前会话不支持 AI 托管");
        }
        DelegationPO existing = active(conversationId);
        if (existing != null) {
            if (existing.getExpiresAt().isBefore(OffsetDateTime.now())) {
                finish(existing, "EXPIRED", "托管已到期");
            } else {
                throw new BizException(ErrorCode.CHAT_TURN_BUSY, "该会话已有活跃托管");
            }
        }
        long participantId = conversation.getOwnerUserId().equals(userId)
                ? conversation.getHumanParticipantId() : conversation.getPeerParticipantId();
        int duration = request.durationMinutes() == null ? 30 : request.durationMinutes();
        int maxTurns = request.maxTurns() == null
                ? ("BOT".equals(conversation.getKind()) ? 10 : 5) : request.maxTurns();
        if ("BOT".equals(conversation.getKind())) {
            if (duration > 60) {
                throw new BizException(ErrorCode.INVALID_PARAM, "机器人演示托管最长 60 分钟");
            }
            if (maxTurns > 20) {
                throw new BizException(ErrorCode.INVALID_PARAM, "机器人演示托管最多 20 轮");
            }
        }
        OffsetDateTime now = OffsetDateTime.now();
        DelegationPO row = new DelegationPO();
        row.setId(IdWorker.getId());
        row.setTenantId(tenantId);
        row.setConversationId(conversationId);
        row.setDelegatorUserId(userId);
        row.setDelegatorParticipantId(participantId);
        row.setMode("AUTO");
        row.setStatus("ACTIVE");
        row.setMaxTurns(maxTurns);
        row.setUsedTurns(0);
        row.setExpiresAt(now.plusMinutes(duration));
        row.setStartedAt(now);
        row.setStartMessageSeq(conversation.getLastMessageSeq() == null
                ? 0L : conversation.getLastMessageSeq());
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        row.setVersion(0);
        try {
            delegationMapper.insert(row);
        } catch (DuplicateKeyException ex) {
            throw new BizException(ErrorCode.CHAT_TURN_BUSY, "该会话已有活跃托管");
        }
        notify(row, null, "delegation.started", Map.of());
        return view(row, userId, conversation.getKind());
    }

    /** 结束当前用户托管（接管）。 */
    public void stop(long tenantId, long userId, long conversationId) {
        requireConversation(tenantId, userId, conversationId);
        DelegationPO row = active(conversationId);
        if (row == null) {
            return;
        }
        if (!row.getDelegatorUserId().equals(userId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "只有委托人可以结束托管");
        }
        finish(row, "REVOKED", "委托人已接管");
    }

    /** 文本消息提交后触发（事务提交后执行）。 */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onHumanMessage(HumanMessageCreated event) {
        executor.execute(() -> handleHumanMessage(event));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onUserTurn(UserTurnCreated event) {
        executor.execute(() -> handleUserTurn(event));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onBotReply(BotReplyCompleted event) {
        executor.execute(() -> handleBotReply(event));
    }

    private void handleUserTurn(UserTurnCreated event) {
        ConversationPO conversation = conversationMapper.selectById(event.conversationId());
        if (conversation == null || !"BOT".equals(conversation.getKind())) {
            return;
        }
        DelegationPO row = active(event.conversationId());
        if (row == null) {
            return;
        }
        MessagePO message = messageMapper.selectById(event.userMessageId());
        if (message != null && message.getDelegationId() != null) {
            return;
        }
        if (event.senderParticipantId() != row.getDelegatorParticipantId()) {
            return;
        }
        if (message == null || message.getDelegationId() == null) {
            notify(row, event.userMessageId(), "delegation.waiting", Map.of());
        }
    }

    private void handleBotReply(BotReplyCompleted event) {
        ConversationPO conversation = conversationMapper.selectById(event.conversationId());
        if (conversation == null || !"BOT".equals(conversation.getKind())) {
            return;
        }
        DelegationPO row = active(event.conversationId());
        if (row == null) {
            return;
        }
        MessagePO reply = messageMapper.selectById(event.assistantMessageId());
        long replySeq = reply == null ? 0 : reply.getSeq();
        executor.execute(() -> {
            sleep(2500);
            DelegationPO latest = active(event.conversationId());
            if (latest == null || !"ACTIVE".equals(latest.getStatus())) {
                return;
            }
            if (hasManualUserAfter(event.conversationId(), latest.getDelegatorParticipantId(), replySeq)) {
                notify(latest, event.assistantMessageId(), "delegation.waiting", Map.of());
                return;
            }
            botTurn(conversation, latest);
        });
    }

    private boolean hasManualUserAfter(long conversationId, long delegatorParticipantId, long seq) {
        Long count = messageMapper.selectCount(new QueryWrapper<MessagePO>()
                .eq("conversation_id", conversationId)
                .eq("role", "user")
                .eq("sender_participant_id", delegatorParticipantId)
                .gt("seq", seq)
                .ne("delivery_status", "discarded")
                .and(w -> w.isNull("delegation_id").or().eq("generated_by", "HUMAN")));
        return count != null && count > 0;
    }

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private void botTurn(ConversationPO conversation, DelegationPO row) {
        if (delegationMapper.claimTurn(row.getId(), OffsetDateTime.now()) == 0) {
            finishIfExhausted(row);
            return;
        }
        DelegationPO current = delegationMapper.selectById(row.getId());
        if (current == null || !"ACTIVE".equals(current.getStatus())
                || current.getExpiresAt().isBefore(OffsetDateTime.now())) {
            return;
        }
        try {
            botReply(conversation, current);
            if (current.getUsedTurns() >= current.getMaxTurns()) {
                finish(current, "EXHAUSTED", "托管轮次已用完");
            }
        } catch (Exception ex) {
            String message = ex.getMessage() == null ? "托管自动对话失败" : ex.getMessage();
            log.warn("[CHAT DELEGATION] bot reply failed delegationId={} err={}",
                    current.getId(), message);
            finish(current, "FAILED", message);
        }
    }

    private void botReply(ConversationPO conversation, DelegationPO row) {
        ChatPreferenceView prefs = preferenceService.get(row.getTenantId(), row.getDelegatorUserId());
        List<MessagePO> rows = new ArrayList<>(messageMapper.selectList(
                new QueryWrapper<MessagePO>()
                        .eq("tenant_id", row.getTenantId())
                        .eq("conversation_id", row.getConversationId())
                        .eq("deleted", 0)
                        .ne("delivery_status", "discarded")
                        .eq("status", "completed")
                        .orderByDesc("seq")
                        .last("LIMIT " + MAX_CONTEXT)));
        Collections.reverse(rows);
        List<ChatLlmMessage> messages = new ArrayList<>();
        messages.add(new ChatLlmMessage("system",
                "你是用户委托的自动对话演示代理。根据最近对话，用第一人称继续与机器人对话。"
                        + "不要解释这是演示。"
                        + ChatStylePolicy.delegationSuffix(prefs.delegationStyle(),
                        prefs.delegationPersona(), prefs.delegationMaxChars())
                        + userContext(prefs)
                        + "\n\nSpeaker contract: you are the USER's proxy, not the other "
                        + "participant. history role=user is the user; history role=assistant "
                        + "is the other participant. Never continue the other participant's "
                        + "sentences or claim their experiences."));
        for (MessagePO item : rows) {
            if (item.getContent() != null && !item.getContent().isBlank()) {
                messages.add(new ChatLlmMessage(item.getRole(), item.getContent()));
            }
        }
        ChatLlmOptions options = modelProfileService.resolveDelegation(row.getTenantId());
        StringBuilder content = new StringBuilder();
        try {
            llmClient.stream(messages, options, content::append);
        } catch (ChatLlmException ex) {
            throw new BizException(ErrorCode.MODEL_SERVICE_UPSTREAM_ERROR, ex.getMessage());
        }
        String reply = ChatStylePolicy.cleanDelegatedReply(content.toString().trim(),
                prefs.delegationMaxChars());
        if (reply.isBlank()) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "AI 未生成有效代答");
        }
        DelegationPO latest = delegationMapper.selectById(row.getId());
        if (latest == null || !"ACTIVE".equals(latest.getStatus())
                || latest.getExpiresAt().isBefore(OffsetDateTime.now())) {
            return;
        }
        TurnResponse response = turnService.submitDelegated(row.getTenantId(),
                row.getDelegatorUserId(), row.getConversationId(), reply,
                "deleg-" + row.getId() + "-" + row.getUsedTurns(), row.getId(), row.getVersion());
        boolean hasAudio = false;
        try {
            List<ChatSpeechService.TtsAudio> audio = speechService.synthesize(reply,
                    prefs.ttsVoiceId(), prefs.ttsSpeed(), row.getTenantId(),
                    row.getDelegatorUserId(), response.userMessageId());
            for (ChatSpeechService.TtsAudio segment : audio) {
                attachmentService.storeTts(row.getTenantId(), row.getConversationId(),
                        response.userMessageId(), segment.jobId(), segment.bytes(), segment.index());
                hasAudio = true;
            }
        } catch (Exception ex) {
            log.warn("[CHAT DELEGATION] bot tts failed delegationId={} err={}",
                    row.getId(), ex.getMessage());
        }
        Map<String, Object> detail = new HashMap<>();
        detail.put("usedTurns", row.getUsedTurns());
        detail.put("maxTurns", row.getMaxTurns());
        detail.put("expiresAt", row.getExpiresAt().toString());
        detail.put("hasAudio", hasAudio);
        notify(row, response.userMessageId(), "delegation.replied", detail);
    }

    private void handleHumanMessage(HumanMessageCreated event) {
        ConversationPO conversation = conversationMapper.selectById(event.conversationId());
        if (conversation == null || !"HUMAN".equals(conversation.getKind())) {
            return;
        }
        DelegationPO row = active(event.conversationId());
        if (row == null) {
            return;
        }
        if (event.senderParticipantId() == row.getDelegatorParticipantId()) {
            finish(row, "REVOKED", "委托人发送消息，已接管");
            return;
        }
        Long peer = conversation.getOwnerUserId().equals(row.getDelegatorUserId())
                ? conversation.getPeerParticipantId() : conversation.getHumanParticipantId();
        if (peer == null || event.senderParticipantId() != peer) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now();
        if (delegationMapper.claimTurn(row.getId(), now) == 0) {
            finishIfExhausted(row);
            return;
        }
        DelegationPO current = delegationMapper.selectById(row.getId());
        if (current == null) {
            return;
        }
        try {
            reply(conversation, current, event.messageId());
            if (current.getUsedTurns() >= current.getMaxTurns()) {
                finish(current, "EXHAUSTED", "托管轮次已用完");
            }
        } catch (Exception ex) {
            String message = ex.getMessage() == null ? "托管代答失败" : ex.getMessage();
            log.warn("[CHAT DELEGATION] reply failed delegationId={} err={}",
                    current.getId(), message);
            delegationMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<DelegationPO>()
                    .eq(DelegationPO::getId, current.getId())
                    .set(DelegationPO::getStatus, "FAILED")
                    .set(DelegationPO::getLastError, truncate(message))
                    .set(DelegationPO::getEndedAt, now)
                    .set(DelegationPO::getUpdatedAt, now));
            notify(current, null, "delegation.failed", Map.of("message", message));
        }
    }

    private void reply(ConversationPO conversation, DelegationPO row, long triggerMessageId) {
        ChatPreferenceView prefs = preferenceService.get(row.getTenantId(), row.getDelegatorUserId());
        List<MessagePO> rows = new ArrayList<>(messageMapper.selectList(
                new QueryWrapper<MessagePO>()
                        .eq("tenant_id", row.getTenantId())
                        .eq("conversation_id", row.getConversationId())
                        .eq("deleted", 0)
                        .ne("delivery_status", "discarded")
                        .eq("status", "completed")
                        .orderByDesc("seq")
                        .last("LIMIT " + MAX_CONTEXT)));
        Collections.reverse(rows);
        List<ChatLlmMessage> messages = new ArrayList<>();
        messages.add(new ChatLlmMessage("system",
                "你是用户委托的对话代理。根据最近对话，用第一人称代用户回复对方。"
                        + "不要冒充对方，不要承诺未授权事项。"
                        + ChatStylePolicy.delegationSuffix(prefs.delegationStyle(),
                        prefs.delegationPersona(), prefs.delegationMaxChars())
                        + userContext(prefs)
                        + "\n\nSpeaker contract: you are the USER's proxy, not the other "
                        + "participant. history role=user is the user; history role=assistant "
                        + "is the other participant. Never continue the other participant's "
                        + "sentences or claim their experiences."));
        for (MessagePO item : rows) {
            if (item.getContent() != null && !item.getContent().isBlank()) {
                messages.add(new ChatLlmMessage(item.getRole(), item.getContent()));
            }
        }
        ChatLlmOptions options = modelProfileService.resolveDelegation(row.getTenantId());
        StringBuilder content = new StringBuilder();
        try {
            llmClient.stream(messages, options, content::append);
        } catch (ChatLlmException ex) {
            throw new BizException(ErrorCode.MODEL_SERVICE_UPSTREAM_ERROR, ex.getMessage());
        }
        String reply = ChatStylePolicy.cleanDelegatedReply(content.toString().trim(),
                prefs.delegationMaxChars());
        if (reply.isBlank()) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "AI 未生成有效代答");
        }
        DelegationPO latest = delegationMapper.selectById(row.getId());
        if (latest == null || !"ACTIVE".equals(latest.getStatus())
                || latest.getExpiresAt().isBefore(OffsetDateTime.now())) {
            return;
        }
        MessagePO message = new MessagePO();
        message.setTenantId(row.getTenantId());
        message.setConversationId(row.getConversationId());
        message.setSeq(conversationMapper.nextMessageSeq(row.getConversationId(), row.getTenantId()));
        message.setSenderParticipantId(row.getDelegatorParticipantId());
        message.setRole("user");
        message.setContent(reply);
        message.setLanguage(com.maas.chat.app.support.ChatLanguageDetector.detect(
                reply, prefs.nativeLanguage() == null ? "zh-CN" : prefs.nativeLanguage()));
        message.setStatus("completed");
        message.setSuccess(true);
        message.setDeliveryStatus("sent");
        message.setGeneratedBy("AI");
        message.setDelegationId(row.getId());
        message.setDelegationVersion(row.getVersion());
        message.setApprovalMode("AUTO");
        message.setDeleted(0);
        message.setVersion(0);
        messageMapper.insert(message);
        translationService.schedule(row.getTenantId(), row.getConversationId(), message.getId(), false);
        Map<String, Object> completed = new HashMap<>();
        completed.put("messageId", message.getId());
        completed.put("role", "user");
        completed.put("finishReason", "stop");
        completed.put("contentLength", reply.length());
        eventService.append(row.getTenantId(), row.getConversationId(), null,
                "message.completed", null, message.getId(), completed);
        boolean hasAudio = false;
        try {
            List<ChatSpeechService.TtsAudio> audio = speechService.synthesize(reply,
                    prefs.ttsVoiceId(), prefs.ttsSpeed(), row.getTenantId(),
                    row.getDelegatorUserId(), message.getId());
            for (ChatSpeechService.TtsAudio segment : audio) {
                AttachmentPO stored = attachmentService.storeTts(row.getTenantId(),
                        row.getConversationId(), message.getId(), segment.jobId(),
                        segment.bytes(), segment.index());
                hasAudio = true;
            }
        } catch (Exception ex) {
            log.warn("[CHAT DELEGATION] tts failed delegationId={} err={}",
                    row.getId(), ex.getMessage());
        }
        Map<String, Object> detail = new HashMap<>();
        detail.put("usedTurns", row.getUsedTurns());
        detail.put("maxTurns", row.getMaxTurns());
        detail.put("expiresAt", row.getExpiresAt().toString());
        detail.put("hasAudio", hasAudio);
        detail.put("triggerMessageId", triggerMessageId);
        notify(row, message.getId(), "delegation.replied", detail);
    }

    private String userContext(ChatPreferenceView prefs) {
        String persona = prefs.userPersona();
        if (persona == null || persona.isBlank()) {
            return "";
        }
        return "\n\n委托人资料：" + persona + "；母语=" + prefs.nativeLanguage()
                + "，第二语言=" + prefs.secondaryLanguage() + "。用母语自然表达，系统会负责翻译。";
    }

    private void finishIfExhausted(DelegationPO row) {
        DelegationPO current = delegationMapper.selectById(row.getId());
        if (current == null) {
            return;
        }
        if (current.getExpiresAt().isBefore(OffsetDateTime.now())) {
            finish(current, "EXPIRED", "托管已到期");
        } else if (current.getUsedTurns() >= current.getMaxTurns()) {
            finish(current, "EXHAUSTED", "托管轮次已用完");
        }
    }

    /** 每分钟结算到期托管。 */
    @Scheduled(fixedDelay = 60_000)
    public void expire() {
        for (DelegationPO row : delegationMapper.findExpired()) {
            finish(row, "EXPIRED", "托管已到期");
        }
    }

    private void finish(DelegationPO row, String status, String reason) {
        DelegationPO current = delegationMapper.selectById(row.getId());
        if (current == null || !"ACTIVE".equals(current.getStatus())) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now();
        ConversationPO conversation = conversationMapper.selectById(row.getConversationId());
        current.setStatus(status);
        current.setEndedAt(now);
        current.setEndReason(reason);
        current.setEndMessageSeq(conversation == null || conversation.getLastMessageSeq() == null
                ? current.getStartMessageSeq() : conversation.getLastMessageSeq());
        current.setUpdatedAt(now);
        if ("FAILED".equals(status)) {
            current.setLastError(truncate(reason));
        }
        delegationMapper.updateById(current);
        notify(current, null, "delegation." + status.toLowerCase(Locale.ROOT),
                Map.of("reason", reason));
    }

    private void notify(DelegationPO row, Long messageId, String type, Map<String, Object> detail) {
        Map<String, Object> data = new HashMap<>(detail);
        data.put("delegationId", row.getId());
        data.put("delegatorUserId", row.getDelegatorUserId());
        data.put("usedTurns", row.getUsedTurns());
        data.put("maxTurns", row.getMaxTurns());
        data.put("expiresAt", row.getExpiresAt().toString());
        data.put("status", row.getStatus());
        data.put("endReason", row.getEndReason());
        data.put("startSeq", row.getStartMessageSeq());
        data.put("endSeq", row.getEndMessageSeq());
        try {
            eventService.append(row.getTenantId(), row.getConversationId(), null, type, null,
                    messageId, data);
        } catch (RuntimeException ex) {
            log.warn("[CHAT DELEGATION] notify failed delegationId={} type={} err={}",
                    row.getId(), type, ex.getMessage());
        }
    }

    private DelegationPO active(long conversationId) {
        return delegationMapper.selectOne(new QueryWrapper<DelegationPO>()
                .eq("conversation_id", conversationId)
                .eq("status", "ACTIVE")
                .last("LIMIT 1"));
    }

    private ConversationPO requireConversation(long tenantId, long userId, long conversationId) {
        ConversationPO conversation = conversationMapper.selectOne(new QueryWrapper<ConversationPO>()
                .eq("tenant_id", tenantId)
                .eq("id", conversationId)
                .eq("deleted", 0)
                .and(w -> w.eq("owner_user_id", userId).or().eq("peer_user_id", userId)));
        if (conversation == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "会话不存在");
        }
        return conversation;
    }

    private DelegationView view(DelegationPO row, long userId, String conversationKind) {
        return new DelegationView(row.getId(), row.getStatus(), row.getMode(),
                row.getMaxTurns(), row.getUsedTurns(), row.getExpiresAt(),
                row.getStartedAt(), row.getEndedAt(), row.getLastError(), row.getEndReason(),
                row.getStartMessageSeq(), row.getEndMessageSeq(), conversationKind,
                row.getDelegatorUserId().equals(userId));
    }

    private String truncate(String value) {
        return value.length() > 500 ? value.substring(0, 500) : value;
    }
}
