/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.chat.adapter.web.dto.AttachmentView;
import com.maas.chat.adapter.web.dto.ChatUserView;
import com.maas.chat.adapter.web.dto.ConversationView;
import com.maas.chat.adapter.web.dto.CreateConversationRequest;
import com.maas.chat.adapter.web.dto.DeletedConversationView;
import com.maas.chat.adapter.web.dto.EmptyCleanupView;
import com.maas.chat.adapter.web.dto.MessageTranslationView;
import com.maas.chat.adapter.web.dto.MessageView;
import com.maas.chat.adapter.web.dto.RoleView;
import com.maas.chat.app.port.ChatEvent;
import com.maas.chat.app.port.HumanMessageCreated;
import com.maas.chat.infrastructure.persistence.mapper.AttachmentMapper;
import com.maas.chat.infrastructure.persistence.mapper.ConversationMapper;
import com.maas.chat.infrastructure.persistence.mapper.ImageTaskMapper;
import com.maas.chat.infrastructure.persistence.mapper.MessageMapper;
import com.maas.chat.infrastructure.persistence.mapper.ParticipantMapper;
import com.maas.chat.infrastructure.persistence.po.AgentProfilePO;
import com.maas.chat.infrastructure.persistence.po.AttachmentPO;
import com.maas.chat.infrastructure.persistence.po.ConversationPO;
import com.maas.chat.infrastructure.persistence.po.ImageTaskPO;
import com.maas.chat.infrastructure.persistence.po.MessagePO;
import com.maas.chat.infrastructure.persistence.po.ParticipantPO;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.tenant.TenantContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 会话、消息与角色卡查询。 */
@Service
public class ChatConversationService {

    private final ConversationMapper conversationMapper;
    private final MessageMapper messageMapper;
    private final ParticipantMapper participantMapper;
    private final AttachmentMapper attachmentMapper;
    private final ImageTaskMapper imageTaskMapper;
    private final ChatParticipantService participantService;
    private final ChatUserDirectoryClient userDirectory;
    private final ChatPresenceService presence;
    private final ChatEventService eventService;
    private final ChatPreferenceService preferenceService;
    private final ChatTranslationService translationService;
    private final ChatAvatarService avatarService;
    private final ApplicationEventPublisher eventPublisher;

    public ChatConversationService(ConversationMapper conversationMapper,
                                   MessageMapper messageMapper,
                                   ParticipantMapper participantMapper,
                                   AttachmentMapper attachmentMapper,
                                   ImageTaskMapper imageTaskMapper,
                                   ChatParticipantService participantService,
                                   ChatUserDirectoryClient userDirectory,
                                   ChatPresenceService presence,
                                   ChatEventService eventService,
                                   ChatPreferenceService preferenceService,
                                   ChatTranslationService translationService,
                                   ChatAvatarService avatarService,
                                   ApplicationEventPublisher eventPublisher) {
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.participantMapper = participantMapper;
        this.attachmentMapper = attachmentMapper;
        this.imageTaskMapper = imageTaskMapper;
        this.participantService = participantService;
        this.userDirectory = userDirectory;
        this.presence = presence;
        this.eventService = eventService;
        this.preferenceService = preferenceService;
        this.translationService = translationService;
        this.avatarService = avatarService;
        this.eventPublisher = eventPublisher;
    }

    /**
     * 获取内置角色卡。
     *
     * @param tenantId 租户 ID
     * @return 角色列表
     */
    public List<RoleView> roles(long tenantId) {
        return participantService.ensureRoles(tenantId);
    }

    /**
     * 创建会话（含角色开场白）。
     *
     * @param tenantId 租户 ID
     * @param userId   用户 ID
     * @param request  创建请求
     * @return 会话视图
     */
    @Transactional
    public ConversationView create(long tenantId, long userId, CreateConversationRequest request) {
        ParticipantPO human = participantService.ensureHuman(tenantId, userId);
        ParticipantPO bot = participantService.requireBot(tenantId, request.roleCode());
        AgentProfilePO profile = participantService.requireProfile(tenantId, bot.getId());
        var prefs = preferenceService.get(tenantId, userId);

        ConversationPO conversation = new ConversationPO();
        conversation.setTenantId(tenantId);
        conversation.setOwnerUserId(userId);
        conversation.setKind("BOT");
        conversation.setHumanParticipantId(human.getId());
        conversation.setBotParticipantId(bot.getId());
        conversation.setOwnerLastReadSeq(0L);
        conversation.setPeerLastReadSeq(0L);
        conversation.setTitle(normalizeTitle(request.title(), bot.getDisplayName()));
        conversation.setLastMessageSeq(0L);
        conversation.setLastEventSeq(0L);
        conversation.setMsgCount(0);
        conversation.setAutoTranslate(prefs.autoTranslate());
        conversation.setAutoSpeak("tourist".equals(request.roleCode())
                || "tourist-fr".equals(request.roleCode())
                || "singer-ru".equals(request.roleCode())
                || "merchant-pt".equals(request.roleCode())
                || "expert-ar".equals(request.roleCode())
                || "engineer-de".equals(request.roleCode())
                || "dancer-es".equals(request.roleCode())
                || "actor-ko".equals(request.roleCode())
                || "tourist-ja".equals(request.roleCode())
                || "restorer-it".equals(request.roleCode())
                || "water-nl".equals(request.roleCode())
                || "pianist-pl".equals(request.roleCode())
                || "curator-tr".equals(request.roleCode())
                || "roaster-vi".equals(request.roleCode())
                || "glass-cz".equals(request.roleCode())
                || "mobility-se".equals(request.roleCode())
                || "furniture-dk".equals(request.roleCode())
                || "marine-no".equals(request.roleCode())
                || "culture-fa".equals(request.roleCode())
                || "choir-ua".equals(request.roleCode())
                || "museum-el".equals(request.roleCode())
                || "botanist-bg".equals(request.roleCode())
                || "editor-cy".equals(request.roleCode())
                || "digital-et".equals(request.roleCode())
                || "food-eu".equals(request.roleCode())
                || "ecology-kk".equals(request.roleCode())
                || "architect-lv".equals(request.roleCode())
                || "textile-bn".equals(request.roleCode())
                || "architect-ca".equals(request.roleCode())
                || "forest-fi".equals(request.roleCode())
                || "heritage-hu".equals(request.roleCode())
                || "ecology-ro".equals(request.roleCode())
                || "folk-sk".equals(request.roleCode())
                || "outdoor-sl".equals(request.roleCode())
                || "mountain-sq".equals(request.roleCode())
                || "editor-ur".equals(request.roleCode())
                || "himalaya-ne".equals(request.roleCode())
                || "agri-mr".equals(request.roleCode())
                || "cinema-te".equals(request.roleCode())
                || "museum-he".equals(request.roleCode())
                || "craft-hi".equals(request.roleCode())
                || "food-th".equals(request.roleCode())
                || "textile-ku".equals(request.roleCode())
                || "publishing-lb".equals(request.roleCode())
                || "wine-sr".equals(request.roleCode())
                || prefs.autoReadTextPeer());
        conversation.setDeleted(0);
        conversation.setVersion(0);
        conversationMapper.insert(conversation);

        if (profile.getGreeting() != null && !profile.getGreeting().isBlank()) {
            MessagePO greeting = new MessagePO();
            greeting.setTenantId(tenantId);
            greeting.setConversationId(conversation.getId());
            greeting.setSeq(conversationMapper.nextMessageSeq(conversation.getId(), tenantId));
            greeting.setSenderParticipantId(bot.getId());
            greeting.setRole("assistant");
            greeting.setContent(profile.getGreeting());
            greeting.setLanguage(profile.getNativeLanguage() == null ? "zh-CN"
                    : profile.getNativeLanguage());
            greeting.setStatus("completed");
            greeting.setSuccess(true);
            greeting.setDeleted(0);
            greeting.setVersion(0);
            messageMapper.insert(greeting);
            scheduleTranslationAfterCommit(tenantId, conversation.getId(), greeting.getId());
        }
        return view(conversation, userId);
    }

    /**
     * 创建真人-真人会话（同租户直接会话）。
     *
     * @param tenantId   租户 ID
     * @param userId     当前用户 ID
     * @param peerUserId 对端用户 ID
     * @return 会话视图
     */
    @Transactional
    public ConversationView createHuman(long tenantId, long userId, long peerUserId) {
        if (userId == peerUserId) {
            throw new BizException(ErrorCode.INVALID_PARAM, "不能和自己聊天");
        }
        ChatUserView peer = userDirectory.get(tenantId, peerUserId);
        if (peer == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        ConversationPO existing = conversationMapper.selectOne(new QueryWrapper<ConversationPO>()
                .eq("tenant_id", tenantId)
                .eq("kind", "HUMAN")
                .eq("deleted", 0)
                .and(w -> w.and(a -> a.eq("owner_user_id", userId).eq("peer_user_id", peerUserId))
                        .or(b -> b.eq("owner_user_id", peerUserId).eq("peer_user_id", userId))));
        if (existing != null) {
            return view(existing, userId);
        }
        ParticipantPO self = participantService.ensureHuman(tenantId, userId, "我");
        ParticipantPO other = participantService.ensureHuman(tenantId, peerUserId,
                peer.displayName() == null ? peer.username() : peer.displayName());
        ConversationPO conversation = new ConversationPO();
        conversation.setTenantId(tenantId);
        conversation.setOwnerUserId(userId);
        conversation.setKind("HUMAN");
        conversation.setHumanParticipantId(self.getId());
        conversation.setPeerUserId(peerUserId);
        conversation.setPeerParticipantId(other.getId());
        conversation.setTitle("与" + other.getDisplayName() + "的对话");
        var prefs = preferenceService.get(tenantId, userId);
        conversation.setAutoTranslate(prefs.autoTranslate());
        conversation.setAutoSpeak(prefs.autoReadTextPeer());
        conversation.setLastMessageSeq(0L);
        conversation.setLastEventSeq(0L);
        conversation.setMsgCount(0);
        conversation.setOwnerLastReadSeq(0L);
        conversation.setPeerLastReadSeq(0L);
        conversation.setDeleted(0);
        conversation.setVersion(0);
        conversationMapper.insert(conversation);
        return view(conversation, userId);
    }

    /**
     * 分页查询当前用户会话。
     *
     * @param tenantId 租户 ID
     * @param userId   用户 ID
     * @param page     页码
     * @param size     每页条数
     * @return 分页会话
     */
    public PageResult<ConversationView> list(long tenantId, long userId, long page, long size) {
        long current = Math.max(1, page);
        long limit = Math.min(Math.max(1, size), 100);
        Page<ConversationPO> result = conversationMapper.selectPage(
                new Page<>(current, limit),
                new QueryWrapper<ConversationPO>()
                        .eq("tenant_id", tenantId)
                        .eq("deleted", 0)
                        .and(w -> w.eq("owner_user_id", userId).or().eq("peer_user_id", userId))
                        .orderByDesc("last_message_at")
                        .orderByDesc("created_at"));
        List<ConversationView> views = new ArrayList<>(result.getRecords().size());
        for (ConversationPO conversation : result.getRecords()) {
            views.add(view(conversation, userId));
        }
        return PageResult.of(current, limit, result.getTotal(), views);
    }

    /**
     * 会话详情。
     *
     * @param tenantId 租户 ID
     * @param userId   用户 ID
     * @param id       会话 ID
     * @return 会话视图
     */
    public ConversationView get(long tenantId, long userId, long id) {
        ConversationPO conversation = require(tenantId, userId, id);
        return view(conversation, userId);
    }

    /**
     * 按序号加载消息。
     *
     * @param tenantId  租户 ID
     * @param userId    用户 ID
     * @param id        会话 ID
     * @param beforeSeq 起始序号（不含），可空
     * @param size      条数
     * @return 升序消息
     */
    public List<MessageView> messages(long tenantId, long userId, long id, Long beforeSeq, int size) {
        ConversationPO conversation = require(tenantId, userId, id);
        int limit = Math.min(Math.max(1, size), 100);
        QueryWrapper<MessagePO> query = new QueryWrapper<MessagePO>()
                .eq("tenant_id", tenantId)
                .eq("conversation_id", id)
                .eq("deleted", 0)
                .ne("delivery_status", "discarded");
        if (!conversation.getOwnerUserId().equals(userId)) {
            query.ne("delivery_status", "draft");
        }
        List<MessagePO> rows;
        if (beforeSeq != null) {
            rows = messageMapper.selectList(query.lt("seq", beforeSeq)
                    .orderByAsc("seq")
                    .last("LIMIT " + limit));
        } else {
            rows = messageMapper.selectList(query.orderByDesc("seq").last("LIMIT " + limit));
            Collections.reverse(rows);
        }
        Map<Long, List<AttachmentView>> attachments = attachments(rows, userId);
        Map<Long, ImageTaskPO> images = imageTasks(rows);
        Map<Long, List<MessageTranslationView>> translations = translations(rows);
        List<MessageView> views = new ArrayList<>(rows.size());
        for (MessagePO row : rows) {
            ImageTaskPO image = images.get(row.getId());
            views.add(toView(row, attachments.getOrDefault(row.getId(), List.of()), image,
                    translations.getOrDefault(row.getId(), List.of())));
        }
        return views;
    }

    /**
     * 更新会话翻译/播报开关。
     *
     * @param tenantId 租户
     * @param userId 用户
     * @param id 会话
     * @param autoTranslate 自动翻译
     * @param autoSpeak 自动播报
     * @return 会话视图
     */
    @Transactional
    public ConversationView updateLanguageSettings(long tenantId, long userId, long id,
                                                   boolean autoTranslate, boolean autoSpeak) {
        ConversationPO conversation = require(tenantId, userId, id);
        conversation.setAutoTranslate(autoTranslate);
        conversation.setAutoSpeak(autoSpeak);
        conversationMapper.updateById(conversation);
        return view(conversation, userId);
    }

    /**
     * 逻辑删除机器人会话；真人会话暂不在本入口处理。
     *
     * @param tenantId 租户 ID
     * @param userId   用户 ID
     * @param id       会话 ID
     */
    public void delete(long tenantId, long userId, long id) {
        ConversationPO conversation = require(tenantId, userId, id);
        if (!"BOT".equals(conversation.getKind())
                || !conversation.getOwnerUserId().equals(userId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "只能删除自己的机器人会话");
        }
        conversationMapper.deleteById(id);
    }

    /**
     * 清理当前用户没有用户发言的机器人会话。
     *
     * @param tenantId 租户 ID
     * @param userId 用户 ID
     * @return 清理结果
     */
    @Transactional
    public EmptyCleanupView deleteEmpty(long tenantId, long userId) {
        List<Long> ids = conversationMapper.selectEmptyBotConversationIds(tenantId, userId);
        for (Long id : ids) {
            conversationMapper.deleteById(id);
        }
        return new EmptyCleanupView(ids.size(), ids);
    }

    /**
     * 查询最近删除的机器人会话。
     *
     * @param tenantId 租户 ID
     * @param userId 用户 ID
     * @return 最近删除
     */
    public List<DeletedConversationView> deleted(long tenantId, long userId) {
        return conversationMapper.selectDeletedBotConversations(tenantId, userId).stream()
                .map(item -> new DeletedConversationView(item.getId(), item.getTitle(),
                        item.getMsgCount(), item.getUpdatedAt()))
                .toList();
    }

    /**
     * 恢复逻辑删除的机器人会话。
     *
     * @param tenantId 租户 ID
     * @param userId 用户 ID
     * @param id 会话 ID
     * @return 恢复后的会话
     */
    @Transactional
    public ConversationView restore(long tenantId, long userId, long id) {
        if (conversationMapper.restoreBotConversation(id, tenantId, userId) == 0) {
            throw new BizException(ErrorCode.NOT_FOUND, "会话不存在或无法恢复");
        }
        return view(require(tenantId, userId, id), userId);
    }

    /**
     * 校验会话归属。
     *
     * @param tenantId 租户 ID
     * @param userId   用户 ID
     * @param id       会话 ID
     * @return 会话
     */
    public ConversationPO require(long tenantId, long userId, long id) {
        ConversationPO conversation = conversationMapper.selectOne(new QueryWrapper<ConversationPO>()
                .eq("tenant_id", tenantId)
                .eq("id", id)
                .eq("deleted", 0));
        if (conversation == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "会话不存在");
        }
        boolean owner = conversation.getOwnerUserId().equals(userId);
        boolean peer = conversation.getPeerUserId() != null
                && conversation.getPeerUserId().equals(userId);
        if (!owner && !peer) {
            throw new BizException(ErrorCode.NOT_FOUND, "会话不存在");
        }
        return conversation;
    }

    /**
     * 标记会话已读。
     *
     * @param tenantId 租户 ID
     * @param userId   用户 ID
     * @param id       会话 ID
     * @param lastSeq  最后已读序号
     */
    public void markRead(long tenantId, long userId, long id, long lastSeq) {
        ConversationPO conversation = require(tenantId, userId, id);
        boolean owner = conversation.getOwnerUserId().equals(userId);
        if (owner) {
            conversation.setOwnerLastReadSeq(Math.max(
                    conversation.getOwnerLastReadSeq() == null ? 0 : conversation.getOwnerLastReadSeq(),
                    lastSeq));
            conversation.setOwnerLastReadAt(OffsetDateTime.now());
        } else {
            conversation.setPeerLastReadSeq(Math.max(
                    conversation.getPeerLastReadSeq() == null ? 0 : conversation.getPeerLastReadSeq(),
                    lastSeq));
            conversation.setPeerLastReadAt(OffsetDateTime.now());
        }
        conversationMapper.updateById(conversation);
        Map<String, Object> data = new HashMap<>();
        data.put("userId", userId);
        data.put("lastReadSeq", lastSeq);
        eventService.publishEphemeral(new ChatEvent(null, null, "read.updated",
                id, null, null, null, OffsetDateTime.now(), data));
    }

    /**
     * 标记语音消息已播放。
     *
     * @param tenantId 租户 ID
     * @param userId   用户 ID
     * @param id       会话 ID
     * @param lastSeq  最后播放的语音序号
     */
    public void markVoicePlayed(long tenantId, long userId, long id, long lastSeq) {
        ConversationPO conversation = require(tenantId, userId, id);
        boolean owner = conversation.getOwnerUserId().equals(userId);
        if (owner) {
            conversation.setOwnerVoicePlayedSeq(Math.max(
                    conversation.getOwnerVoicePlayedSeq() == null ? 0 : conversation.getOwnerVoicePlayedSeq(),
                    lastSeq));
        } else {
            conversation.setPeerVoicePlayedSeq(Math.max(
                    conversation.getPeerVoicePlayedSeq() == null ? 0 : conversation.getPeerVoicePlayedSeq(),
                    lastSeq));
        }
        conversationMapper.updateById(conversation);
        Map<String, Object> data = new HashMap<>();
        data.put("userId", userId);
        data.put("lastSeq", lastSeq);
        eventService.publishEphemeral(new ChatEvent(null, null, "voice.played",
                id, null, null, null, OffsetDateTime.now(), data));
    }

    /**
     * 发送真人消息（不触发机器人）。
     *
     * @param tenantId 租户 ID
     * @param userId   用户 ID
     * @param id       会话 ID
     * @param content  内容
     * @param clientMsgId 客户端幂等 ID
     * @return 消息
     */
    @Transactional
    public MessageView sendHumanMessage(long tenantId, long userId, long id, String content,
                                        String clientMsgId) {
        ConversationPO conversation = require(tenantId, userId, id);
        if (!"HUMAN".equals(conversation.getKind())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "该会话不是真人会话");
        }
        Long sender = conversation.getOwnerUserId().equals(userId)
                ? conversation.getHumanParticipantId() : conversation.getPeerParticipantId();
        Long seq = conversationMapper.nextMessageSeq(id, tenantId);
        MessagePO message = new MessagePO();
        message.setTenantId(tenantId);
        message.setConversationId(id);
        message.setSeq(seq);
        message.setSenderParticipantId(sender);
        message.setRole("user");
        message.setContent(content.trim());
        message.setLanguage(preferenceService.get(tenantId, userId).nativeLanguage());
        message.setStatus("completed");
        message.setSuccess(true);
        message.setDeliveryStatus("sent");
        message.setGeneratedBy("HUMAN");
        message.setDeleted(0);
        message.setVersion(0);
        messageMapper.insert(message);
        Map<String, Object> data = new HashMap<>();
        data.put("messageId", message.getId());
        data.put("role", "user");
        data.put("finishReason", "stop");
        data.put("contentLength", message.getContent().length());
        eventService.append(tenantId, id, null, "message.completed", null,
                message.getId(), data);
        eventPublisher.publishEvent(new HumanMessageCreated(tenantId, id, message.getId(), sender));
        return toView(message, List.of(), null, List.of());
    }

    /**
     * 消息视图。
     *
     * @param message 消息
     * @return 视图
     */
    public MessageView toView(MessagePO message, List<AttachmentView> attachments,
                              ImageTaskPO imageTask, List<MessageTranslationView> translations) {
        return new MessageView(message.getId(), message.getSeq(), message.getSenderParticipantId(),
                message.getRole(), message.getContent(), message.getStatus(), message.getModel(),
                message.getSuccess(), message.getErrorMessage(), message.getCreatedAt(), attachments,
                imageTask == null ? null : imageTask.getId(),
                imageTask == null ? null : imageTask.getStatus(),
                imageTask == null ? null : imageTask.getProgress(),
                message.getDeliveryStatus(), message.getGeneratedBy(), message.getApprovedBy(),
                message.getDelegationId(), message.getApprovalMode(), message.getDraftExpiresAt(),
                message.getLanguage(), translations);
    }

    private Map<Long, List<MessageTranslationView>> translations(List<MessagePO> messages) {
        if (messages.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = messages.stream().map(MessagePO::getId).toList();
        Map<Long, List<MessageTranslationView>> result = new HashMap<>();
        for (var po : translationService.translations(ids)) {
            result.computeIfAbsent(po.getMessageId(), key -> new ArrayList<>())
                    .add(translationService.toView(po));
        }
        return result;
    }

    private Map<Long, ImageTaskPO> imageTasks(List<MessagePO> messages) {
        if (messages.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = messages.stream().map(MessagePO::getId).toList();
        List<ImageTaskPO> rows = imageTaskMapper.selectList(new QueryWrapper<ImageTaskPO>()
                .in("message_id", ids));
        Map<Long, ImageTaskPO> result = new HashMap<>();
        for (ImageTaskPO row : rows) {
            result.put(row.getMessageId(), row);
        }
        return result;
    }

    private Map<Long, List<AttachmentView>> attachments(List<MessagePO> messages, long viewerUserId) {
        if (messages.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = messages.stream().map(MessagePO::getId).toList();
        List<AttachmentPO> rows = attachmentMapper.selectList(new QueryWrapper<AttachmentPO>()
                .in("message_id", ids)
                .and(w -> w.isNull("owner_user_id").or().eq("owner_user_id", viewerUserId))
                .orderByAsc("segment_index")
                .orderByAsc("created_at"));
        Map<Long, List<AttachmentView>> result = new HashMap<>();
        for (AttachmentPO row : rows) {
            result.computeIfAbsent(row.getMessageId(), key -> new ArrayList<>())
                    .add(new AttachmentView(row.getId(), row.getKind(), row.getSegmentIndex(),
                            row.getContentType(), row.getBytes(),
                            row.getThumbnailKey() != null && !row.getThumbnailKey().isBlank()));
        }
        return result;
    }

    private ConversationView view(ConversationPO conversation, long viewerUserId) {
        boolean human = "HUMAN".equals(conversation.getKind());
        ParticipantPO other = human
                ? participantMapper.selectById(conversation.getPeerParticipantId() == null
                ? conversation.getHumanParticipantId() : conversation.getPeerParticipantId())
                : participantMapper.selectById(conversation.getBotParticipantId());
        ParticipantPO bot = human ? null
                : participantMapper.selectById(conversation.getBotParticipantId());
        ParticipantPO viewer = participantMapper.selectById(
                conversation.getOwnerUserId().equals(viewerUserId)
                        ? conversation.getHumanParticipantId() : conversation.getPeerParticipantId());
        boolean owner = conversation.getOwnerUserId().equals(viewerUserId);
        long lastSeq = conversation.getLastMessageSeq() == null ? 0 : conversation.getLastMessageSeq();
        long readSeq = owner
                ? (conversation.getOwnerLastReadSeq() == null ? 0 : conversation.getOwnerLastReadSeq())
                : (conversation.getPeerLastReadSeq() == null ? 0 : conversation.getPeerLastReadSeq());
        long peerReadSeq = owner
                ? (conversation.getPeerLastReadSeq() == null ? 0 : conversation.getPeerLastReadSeq())
                : (conversation.getOwnerLastReadSeq() == null ? 0 : conversation.getOwnerLastReadSeq());
        long voicePlayedSeq = owner
                ? (conversation.getOwnerVoicePlayedSeq() == null ? 0 : conversation.getOwnerVoicePlayedSeq())
                : (conversation.getPeerVoicePlayedSeq() == null ? 0 : conversation.getPeerVoicePlayedSeq());
        long peerVoicePlayedSeq = owner
                ? (conversation.getPeerVoicePlayedSeq() == null ? 0 : conversation.getPeerVoicePlayedSeq())
                : (conversation.getOwnerVoicePlayedSeq() == null ? 0 : conversation.getOwnerVoicePlayedSeq());
        long myParticipant = owner
                ? conversation.getHumanParticipantId() : conversation.getPeerParticipantId();
        Long unread = human ? messageMapper.selectCount(new QueryWrapper<MessagePO>()
                .eq("tenant_id", conversation.getTenantId())
                .eq("conversation_id", conversation.getId())
                .eq("deleted", 0)
                .gt("seq", readSeq)
                .ne("sender_participant_id", myParticipant)
                .ne("delivery_status", "draft")
                .ne("delivery_status", "discarded")) : 0L;
        return new ConversationView(
                conversation.getId(),
                conversation.getKind() == null ? "BOT" : conversation.getKind(),
                conversation.getTitle(),
                conversation.getBotParticipantId(),
                human ? null : (other == null ? null : other.getCode()),
                other == null ? "对话" : other.getDisplayName(),
                other == null ? null : other.getAvatarUrl(),
                avatarService.url(bot),
                human ? avatarService.url(other) : null,
                avatarService.url(viewer),
                conversation.getPeerParticipantId(),
                other == null ? null : other.getDisplayName(),
                viewerUserId,
                myParticipant,
                human && conversation.getPeerUserId() != null && presence.isOnline(conversation.getPeerUserId()),
                unread == null ? 0 : unread.intValue(),
                lastSeq,
                readSeq,
                peerReadSeq,
                voicePlayedSeq,
                peerVoicePlayedSeq,
                conversation.getLastMessageAt(),
                conversation.getMsgCount(),
                conversation.getLastEventSeq(),
                !Boolean.FALSE.equals(conversation.getAutoTranslate()),
                Boolean.TRUE.equals(conversation.getAutoSpeak()),
                conversation.getCreatedAt());
    }

    private void scheduleTranslationAfterCommit(long tenantId, long conversationId, long messageId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    translationService.schedule(tenantId, conversationId, messageId, false);
                }
            });
        } else {
            translationService.schedule(tenantId, conversationId, messageId, false);
        }
    }

    private String normalizeTitle(String title, String botName) {
        String value = title == null || title.isBlank() ? "与" + botName + "的对话" : title.trim();
        return value.length() > 200 ? value.substring(0, 200) : value;
    }
}
