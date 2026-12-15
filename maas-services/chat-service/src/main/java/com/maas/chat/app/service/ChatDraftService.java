/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.chat.adapter.web.dto.DraftCreateRequest;
import com.maas.chat.adapter.web.dto.DraftView;
import com.maas.chat.adapter.web.dto.TurnResponse;
import com.maas.chat.app.port.ChatLlmClient;
import com.maas.chat.app.port.ChatLlmException;
import com.maas.chat.app.port.ChatLlmMessage;
import com.maas.chat.app.port.ChatLlmOptions;
import com.maas.chat.infrastructure.persistence.mapper.ConversationMapper;
import com.maas.chat.infrastructure.persistence.mapper.DraftAuditMapper;
import com.maas.chat.infrastructure.persistence.mapper.MessageMapper;
import com.maas.chat.infrastructure.persistence.po.ConversationPO;
import com.maas.chat.infrastructure.persistence.po.DraftAuditPO;
import com.maas.chat.infrastructure.persistence.po.MessagePO;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.web.security.UserContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** AI 代写草稿：生成、编辑、发送、丢弃与过期。 */
@Service
public class ChatDraftService {

    private static final Logger log = LoggerFactory.getLogger(ChatDraftService.class);
    private static final int MAX_CONTEXT = 10;

    private final ChatConversationService conversationService;
    private final ConversationMapper conversationMapper;
    private final MessageMapper messageMapper;
    private final ChatParticipantService participantService;
    private final ChatModelProfileService modelProfileService;
    private final ChatLlmClient llmClient;
    private final ChatTurnService turnService;
    private final DraftAuditMapper auditMapper;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public ChatDraftService(ChatConversationService conversationService,
                            ConversationMapper conversationMapper,
                            MessageMapper messageMapper,
                            ChatParticipantService participantService,
                            ChatModelProfileService modelProfileService,
                            ChatLlmClient llmClient,
                            ChatTurnService turnService,
                            DraftAuditMapper auditMapper,
                            ObjectMapper objectMapper,
                            TransactionTemplate transactionTemplate) {
        this.conversationService = conversationService;
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.participantService = participantService;
        this.modelProfileService = modelProfileService;
        this.llmClient = llmClient;
        this.turnService = turnService;
        this.auditMapper = auditMapper;
        this.objectMapper = objectMapper;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * 生成草稿（替换已有活跃草稿）。
     *
     * @param tenantId       租户 ID
     * @param userId         用户 ID
     * @param conversationId 会话 ID
     * @param request        请求
     * @return 草稿
     */
    public DraftView create(long tenantId, long userId, long conversationId,
                            DraftCreateRequest request) {
        ConversationPO conversation = conversationService.require(tenantId, userId, conversationId);
        if (!"BOT".equals(conversation.getKind())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "真人会话暂不支持 AI 代写");
        }
        String style = request.style() == null ? "CONCISE" : request.style();
        List<ChatLlmMessage> messages = prompt(tenantId, conversationId, userId, request.intent(), style);
        ChatLlmOptions options = modelProfileService.resolve(tenantId,
                participantService.requireProfile(tenantId, conversation.getBotParticipantId()));
        StringBuilder generated = new StringBuilder();
        try {
            llmClient.stream(messages, options, generated::append);
        } catch (ChatLlmException ex) {
            throw new BizException(ErrorCode.MODEL_SERVICE_UPSTREAM_ERROR, ex.getMessage());
        }
        String content = generated.toString().trim();
        if (content.isBlank()) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "AI 未生成有效草稿");
        }
        DraftView view = transactionTemplate.execute(status -> {
            discardActive(tenantId, userId, conversationId, "replaced");
            MessagePO draft = new MessagePO();
            draft.setTenantId(tenantId);
            draft.setConversationId(conversationId);
            draft.setSeq(conversationMapper.nextMessageSeq(conversationId, tenantId));
            draft.setSenderParticipantId(conversation.getHumanParticipantId());
            draft.setRole("user");
            draft.setContent(content);
            draft.setStatus("completed");
            draft.setSuccess(true);
            draft.setDeliveryStatus("draft");
            draft.setGeneratedBy("AI");
            draft.setDraftStyle(style);
            draft.setDraftExpiresAt(OffsetDateTime.now().plusHours(24));
            draft.setDeleted(0);
            draft.setVersion(0);
            messageMapper.insert(draft);
            audit(tenantId, conversationId, draft.getId(), "create",
                    Map.of("style", style, "length", content.length()));
            return new DraftView(draft.getId(), draft.getContent(), style, "draft",
                    draft.getDraftExpiresAt());
        });
        if (view == null) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "草稿创建失败");
        }
        return view;
    }

    /**
     * 更新草稿正文。
     *
     * @param tenantId       租户 ID
     * @param userId         用户 ID
     * @param conversationId 会话 ID
     * @param draftId        草稿 ID
     * @param content        新正文
     * @return 草稿
     */
    public DraftView update(long tenantId, long userId, long conversationId, long draftId,
                            String content) {
        conversationService.require(tenantId, userId, conversationId);
        MessagePO draft = requireDraft(tenantId, conversationId, draftId);
        String value = content.trim();
        if (value.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "草稿不能为空");
        }
        draft.setContent(value);
        messageMapper.updateById(draft);
        audit(tenantId, conversationId, draftId, "update", Map.of("length", value.length()));
        return view(draft);
    }

    /**
     * 发送草稿。
     *
     * @param tenantId       租户 ID
     * @param userId         用户 ID
     * @param conversationId 会话 ID
     * @param draftId        草稿 ID
     * @return 202
     */
    public TurnResponse send(long tenantId, long userId, long conversationId, long draftId) {
        conversationService.require(tenantId, userId, conversationId);
        requireDraft(tenantId, conversationId, draftId);
        TurnResponse response = turnService.submitDraft(tenantId, userId, conversationId, draftId);
        audit(tenantId, conversationId, draftId, "send",
                Map.of("turnId", response.turnId()));
        return response;
    }

    /**
     * 丢弃草稿。
     *
     * @param tenantId       租户 ID
     * @param userId         用户 ID
     * @param conversationId 会话 ID
     * @param draftId        草稿 ID
     */
    public void discard(long tenantId, long userId, long conversationId, long draftId) {
        conversationService.require(tenantId, userId, conversationId);
        MessagePO draft = requireDraft(tenantId, conversationId, draftId);
        draft.setDeliveryStatus("discarded");
        messageMapper.updateById(draft);
        audit(tenantId, conversationId, draftId, "discard", Map.of());
    }

    /** 每分钟清理过期草稿。 */
    @Scheduled(fixedDelay = 60_000)
    public void expireDrafts() {
        List<MessagePO> rows = messageMapper.selectList(new QueryWrapper<MessagePO>()
                .eq("delivery_status", "draft")
                .isNotNull("draft_expires_at")
                .lt("draft_expires_at", OffsetDateTime.now())
                .last("LIMIT 100"));
        for (MessagePO draft : rows) {
            draft.setDeliveryStatus("discarded");
            messageMapper.updateById(draft);
            audit(draft.getTenantId(), draft.getConversationId(), draft.getId(), "expire", Map.of());
        }
        if (!rows.isEmpty()) {
            log.info("[CHAT DRAFT] expired {} drafts", rows.size());
        }
    }

    private List<ChatLlmMessage> prompt(long tenantId, long conversationId, long userId,
                                        String intent, String style) {
        List<MessagePO> rows = new ArrayList<>(messageMapper.selectList(
                new QueryWrapper<MessagePO>()
                        .eq("tenant_id", tenantId)
                        .eq("conversation_id", conversationId)
                        .eq("deleted", 0)
                        .ne("delivery_status", "draft")
                        .ne("delivery_status", "discarded")
                        .eq("status", "completed")
                        .orderByDesc("seq")
                        .last("LIMIT " + MAX_CONTEXT)));
        Collections.reverse(rows);
        List<ChatLlmMessage> messages = new ArrayList<>();
        messages.add(new ChatLlmMessage("system",
                "你是用户的写作助手。根据最近对话和用户意图，起草一条用户要发送给对方的消息。"
                        + "使用第一人称，只输出消息正文，不要解释。风格：" + styleText(style)));
        for (MessagePO row : rows) {
            if (row.getContent() != null && !row.getContent().isBlank()) {
                messages.add(new ChatLlmMessage(row.getRole(), row.getContent()));
            }
        }
        messages.add(new ChatLlmMessage("user", "我的意图：" + intent.trim()));
        return messages;
    }

    private void discardActive(long tenantId, long userId, long conversationId, String reason) {
        List<MessagePO> rows = messageMapper.selectList(new QueryWrapper<MessagePO>()
                .eq("tenant_id", tenantId)
                .eq("conversation_id", conversationId)
                .eq("delivery_status", "draft"));
        for (MessagePO row : rows) {
            row.setDeliveryStatus("discarded");
            messageMapper.updateById(row);
            audit(tenantId, conversationId, row.getId(), "discard",
                    Map.of("reason", reason));
        }
    }

    private MessagePO requireDraft(long tenantId, long conversationId, long draftId) {
        MessagePO draft = messageMapper.selectOne(new QueryWrapper<MessagePO>()
                .eq("tenant_id", tenantId)
                .eq("conversation_id", conversationId)
                .eq("id", draftId)
                .eq("deleted", 0));
        if (draft == null || !"draft".equals(draft.getDeliveryStatus())) {
            throw new BizException(ErrorCode.NOT_FOUND, "草稿不存在或已处理");
        }
        if (draft.getDraftExpiresAt() != null
                && draft.getDraftExpiresAt().isBefore(OffsetDateTime.now())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "草稿已过期");
        }
        return draft;
    }

    private DraftView view(MessagePO draft) {
        return new DraftView(draft.getId(), draft.getContent(), draft.getDraftStyle(),
                draft.getDeliveryStatus(), draft.getDraftExpiresAt());
    }

    private String styleText(String style) {
        return switch (style == null ? "CONCISE" : style.toUpperCase(Locale.ROOT)) {
            case "FORMAL" -> "正式、专业、礼貌";
            case "CASUAL" -> "口语、自然、简短";
            default -> "简洁、直接、信息完整";
        };
    }

    private void audit(long tenantId, long conversationId, Long messageId,
                       String action, Map<String, Object> detail) {
        DraftAuditPO row = new DraftAuditPO();
        row.setTenantId(tenantId);
        row.setConversationId(conversationId);
        row.setMessageId(messageId);
        UserContext context = UserContext.get();
        row.setActor(context == null ? null : (context.getUsername() == null
                ? context.getUserId() : context.getUsername()));
        row.setAction(action);
        try {
            row.setDetailJson(objectMapper.writeValueAsString(new HashMap<>(detail)));
        } catch (Exception ignored) {
            row.setDetailJson(null);
        }
        auditMapper.insert(row);
    }
}
