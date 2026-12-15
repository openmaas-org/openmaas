/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.maas.chat.adapter.web.dto.AttachmentView;
import com.maas.chat.infrastructure.persistence.mapper.MessageMapper;
import com.maas.chat.infrastructure.persistence.po.AttachmentPO;
import com.maas.chat.infrastructure.persistence.po.MessagePO;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** 消息手动朗读：按用户持久化私有 TTS 音频，命中缓存不重复合成。 */
@Service
public class ChatReadAloudService {

    private static final int MAX_TEXT_CHARS = 8000;

    private final ChatConversationService conversationService;
    private final MessageMapper messageMapper;
    private final ChatAttachmentService attachmentService;
    private final ChatSpeechService speechService;

    public ChatReadAloudService(ChatConversationService conversationService,
                                MessageMapper messageMapper,
                                ChatAttachmentService attachmentService,
                                ChatSpeechService speechService) {
        this.conversationService = conversationService;
        this.messageMapper = messageMapper;
        this.attachmentService = attachmentService;
        this.speechService = speechService;
    }

    /**
     * 朗读消息；返回当前用户可见的 TTS 附件。
     *
     * @param tenantId       租户 ID
     * @param userId         用户 ID
     * @param conversationId 会话 ID
     * @param messageId      消息 ID
     * @param text           待朗读纯文本
     * @param voiceId        音色
     * @param speed          语速
     * @return 附件
     */
    @Transactional
    public List<AttachmentView> read(long tenantId, long userId, long conversationId,
                                     long messageId, String text, String voiceId,
                                     BigDecimal speed) {
        conversationService.require(tenantId, userId, conversationId);
        MessagePO message = messageMapper.selectOne(new QueryWrapper<MessagePO>()
                .eq("tenant_id", tenantId)
                .eq("conversation_id", conversationId)
                .eq("id", messageId)
                .eq("deleted", 0));
        if (message == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "消息不存在");
        }
        String normalized = text == null ? "" : text.trim();
        if (normalized.isEmpty()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "朗读文本不能为空");
        }
        if (normalized.length() > MAX_TEXT_CHARS) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "朗读文本不能超过 " + MAX_TEXT_CHARS + " 字");
        }
        String voice = voiceId == null || voiceId.isBlank() ? "zf_001" : voiceId.trim();
        BigDecimal rate = speed == null ? BigDecimal.ONE : speed;
        String hash = sha256(normalized);
        List<AttachmentPO> cached = attachmentService.findUserTts(
                tenantId, messageId, userId, voice, rate, hash);
        if (!cached.isEmpty()) {
            return views(cached);
        }
        List<ChatSpeechService.TtsAudio> audios = speechService.synthesize(
                normalized, voice, rate, tenantId, userId, messageId);
        List<AttachmentView> views = new ArrayList<>(audios.size());
        for (ChatSpeechService.TtsAudio audio : audios) {
            AttachmentPO stored = attachmentService.storeUserTts(tenantId, conversationId,
                    messageId, userId, voice, rate, hash, audio.jobId(), audio.bytes(),
                    audio.index());
            views.add(new AttachmentView(stored.getId(), stored.getKind(),
                    stored.getSegmentIndex(), stored.getContentType(), stored.getBytes(), false));
        }
        return views;
    }

    /**
     * 流式朗读：逐段合成并回调，客户端可首段即播。
     *
     * @param tenantId       租户 ID
     * @param userId         用户 ID
     * @param conversationId 会话 ID
     * @param messageId      消息 ID
     * @param text           待朗读纯文本
     * @param voiceId        音色
     * @param speed          语速
     * @param onSegment      分段回调
     * @param onFailure      分段失败回调
     */
    public void stream(long tenantId, long userId, long conversationId, long messageId,
                       String text, String voiceId, BigDecimal speed,
                       Consumer<SegmentEvent> onSegment,
                       BiConsumer<Integer, String> onFailure) {
        ConversationContext context = validate(tenantId, userId, conversationId, messageId,
                text, voiceId, speed);
        List<String> segments = ChatSpeechService.splitForTts(context.normalized());
        int total = segments.size();
        for (int index = 0; index < total; index += 1) {
            int current = index;
            String segment = segments.get(index);
            String hash = sha256(segment);
            try {
                AttachmentPO cached = attachmentService.findUserTts(tenantId, messageId, userId,
                                context.voice(), context.rate(), hash).stream()
                        .filter(item -> item.getSegmentIndex() != null
                                && item.getSegmentIndex() == current)
                        .findFirst().orElse(null);
                if (cached != null) {
                    onSegment.accept(event(index, total, cached));
                    continue;
                }
                List<ChatSpeechService.TtsAudio> audios = speechService.synthesize(
                        segment, context.voice(), context.rate(), tenantId, userId, messageId);
                if (audios.isEmpty()) {
                    throw new IllegalStateException("语音产物缺失");
                }
                ChatSpeechService.TtsAudio audio = audios.get(0);
                AttachmentPO stored = attachmentService.storeUserTts(tenantId, conversationId,
                        messageId, userId, context.voice(), context.rate(), hash, audio.jobId(),
                        audio.bytes(), index);
                onSegment.accept(event(index, total, stored));
            } catch (RuntimeException ex) {
                String message = ex.getMessage() == null ? "朗读失败" : ex.getMessage();
                onFailure.accept(index, message);
            }
        }
    }

    private ConversationContext validate(long tenantId, long userId, long conversationId,
                                         long messageId, String text, String voiceId,
                                         BigDecimal speed) {
        conversationService.require(tenantId, userId, conversationId);
        MessagePO message = messageMapper.selectOne(new QueryWrapper<MessagePO>()
                .eq("tenant_id", tenantId)
                .eq("conversation_id", conversationId)
                .eq("id", messageId)
                .eq("deleted", 0));
        if (message == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "消息不存在");
        }
        String normalized = text == null ? "" : text.trim();
        if (normalized.isEmpty()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "朗读文本不能为空");
        }
        if (normalized.length() > MAX_TEXT_CHARS) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "朗读文本不能超过 " + MAX_TEXT_CHARS + " 字");
        }
        return new ConversationContext(normalized,
                voiceId == null || voiceId.isBlank() ? "zf_001" : voiceId.trim(),
                speed == null ? BigDecimal.ONE : speed);
    }

    private SegmentEvent event(int index, int total, AttachmentPO attachment) {
        return new SegmentEvent(index, total, attachment.getId(), attachment.getKind(),
                attachment.getSegmentIndex(), attachment.getContentType(),
                attachment.getBytes());
    }

    private List<AttachmentView> views(List<AttachmentPO> attachments) {
        return attachments.stream()
                .map(attachment -> new AttachmentView(attachment.getId(), attachment.getKind(),
                        attachment.getSegmentIndex(), attachment.getContentType(),
                        attachment.getBytes(), false))
                .toList();
    }

    private record ConversationContext(String normalized, String voice, BigDecimal rate) {
    }

    /** 流式朗读分段事件。 */
    public record SegmentEvent(int index, int total, Long attachmentId, String kind,
                               Integer segmentIndex, String contentType, Long bytes) {
    }

    private String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("计算朗读文本哈希失败", ex);
        }
    }
}
