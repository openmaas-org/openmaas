/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.maas.chat.adapter.web.dto.AttachmentView;
import com.maas.chat.adapter.web.dto.MessageView;
import com.maas.chat.infrastructure.persistence.mapper.ConversationMapper;
import com.maas.chat.infrastructure.persistence.mapper.MessageMapper;
import com.maas.chat.infrastructure.persistence.po.AttachmentPO;
import com.maas.chat.infrastructure.persistence.po.ConversationPO;
import com.maas.chat.infrastructure.persistence.po.MessagePO;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 真人会话本地图片/语音消息。 */
@Service
public class ChatHumanMediaService {

    private static final long MAX_IMAGE_BYTES = 10L * 1024 * 1024;
    private static final long MAX_AUDIO_BYTES = 10L * 1024 * 1024;
    private static final Set<String> AUDIO_EXTENSIONS = Set.of(
            "webm", "wav", "mp3", "m4a", "ogg", "flac");

    private final ChatConversationService conversationService;
    private final ConversationMapper conversationMapper;
    private final MessageMapper messageMapper;
    private final ChatAttachmentService attachmentService;
    private final ChatSpeechService speechService;
    private final ChatEventService eventService;

    public ChatHumanMediaService(ChatConversationService conversationService,
                                 ConversationMapper conversationMapper,
                                 MessageMapper messageMapper,
                                 ChatAttachmentService attachmentService,
                                 ChatSpeechService speechService,
                                 ChatEventService eventService) {
        this.conversationService = conversationService;
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.attachmentService = attachmentService;
        this.speechService = speechService;
        this.eventService = eventService;
    }

    /**
     * 发送本地图片消息。
     *
     * @param tenantId       租户 ID
     * @param userId         用户 ID
     * @param conversationId 会话 ID
     * @param file           图片
     * @param caption        文案
     * @return 消息
     */
    @Transactional
    public MessageView sendImage(long tenantId, long userId, long conversationId,
                                 MultipartFile file, String caption) {
        ConversationPO conversation = conversationService.require(tenantId, userId, conversationId);
        if (!"HUMAN".equals(conversation.getKind())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "真人图片只支持真人会话");
        }
        validate(file);
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "读取图片失败");
        }
        long sender = conversation.getOwnerUserId().equals(userId)
                ? conversation.getHumanParticipantId() : conversation.getPeerParticipantId();
        MessagePO message = new MessagePO();
        message.setTenantId(tenantId);
        message.setConversationId(conversationId);
        message.setSeq(conversationMapper.nextMessageSeq(conversationId, tenantId));
        message.setSenderParticipantId(sender);
        message.setRole("user");
        message.setContent(caption == null ? "" : caption.trim());
        message.setStatus("completed");
        message.setSuccess(true);
        message.setDeliveryStatus("sent");
        message.setGeneratedBy("HUMAN");
        message.setDeleted(0);
        message.setVersion(0);
        messageMapper.insert(message);
        AttachmentPO attachment = attachmentService.storeLocalImage(tenantId, conversationId,
                message.getId(), bytes, file.getContentType());
        Map<String, Object> data = Map.of(
                "messageId", message.getId(),
                "role", "user",
                "finishReason", "stop",
                "contentLength", message.getContent().length());
        eventService.append(tenantId, conversationId, null, "message.completed", null,
                message.getId(), new java.util.HashMap<>(data));
        AttachmentView view = new AttachmentView(attachment.getId(), attachment.getKind(),
                attachment.getSegmentIndex(), attachment.getContentType(), attachment.getBytes(),
                attachment.getThumbnailKey() != null);
        return conversationService.toView(message, List.of(view), null, List.of());
    }

    /**
     * 发送本地语音消息（原声 + 自动 ASR，不触发 AI 回复）。
     *
     * @param tenantId       租户 ID
     * @param userId         用户 ID
     * @param conversationId 会话 ID
     * @param file           音频
     * @return 消息
     */
    @Transactional
    public MessageView sendVoice(long tenantId, long userId, long conversationId,
                                 MultipartFile file, String language) {
        ConversationPO conversation = conversationService.require(tenantId, userId, conversationId);
        if (!"HUMAN".equals(conversation.getKind())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "真人语音只支持真人会话");
        }
        String lang = language == null || language.isBlank() ? "zh-CN" : language;
        validateAudio(file);
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "读取音频失败");
        }
        String extension = audioExtension(file);
        String contentType = file.getContentType() == null ? "audio/webm" : file.getContentType();
        AttachmentPO attachment = attachmentService.storeOriginal(
                tenantId, conversationId, bytes, contentType, extension);
        String transcript = "";
        String error = null;
        try {
            transcript = speechService.transcribe(bytes, "voice." + extension, contentType,
                    lang, tenantId, userId,
                    "chat-human-asr-" + conversationId + "-" + UUID.randomUUID());
        } catch (RuntimeException ex) {
            String reason = ex.getMessage() == null ? "语音服务不可用" : ex.getMessage();
            error = truncate("语音转写失败：" + reason, 512);
        }
        long sender = conversation.getOwnerUserId().equals(userId)
                ? conversation.getHumanParticipantId() : conversation.getPeerParticipantId();
        MessagePO message = new MessagePO();
        message.setTenantId(tenantId);
        message.setConversationId(conversationId);
        message.setSeq(conversationMapper.nextMessageSeq(conversationId, tenantId));
        message.setSenderParticipantId(sender);
        message.setRole("user");
        message.setContent(transcript.trim());
        message.setLanguage(lang);
        message.setStatus("completed");
        message.setSuccess(error == null);
        message.setErrorMessage(error);
        message.setDeliveryStatus("sent");
        message.setGeneratedBy("HUMAN");
        message.setDeleted(0);
        message.setVersion(0);
        messageMapper.insert(message);
        attachmentService.attachToMessage(attachment.getId(), message.getId(), tenantId);
        Map<String, Object> data = new java.util.HashMap<>();
        data.put("messageId", message.getId());
        data.put("role", "user");
        data.put("finishReason", "stop");
        data.put("contentLength", message.getContent().length());
        if (error != null) {
            data.put("transcriptFailed", true);
        }
        eventService.append(tenantId, conversationId, null, "message.completed", null,
                message.getId(), data);
        attachment.setMessageId(message.getId());
        AttachmentView view = new AttachmentView(attachment.getId(), attachment.getKind(),
                attachment.getSegmentIndex(), attachment.getContentType(), attachment.getBytes(), false);
        return conversationService.toView(message, List.of(view), null, List.of());
    }

    private void validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "图片不能为空");
        }
        if (file.getSize() > MAX_IMAGE_BYTES) {
            throw new BizException(ErrorCode.INVALID_PARAM, "图片不能超过 10MB");
        }
        String type = file.getContentType();
        if (type == null || (!type.equals("image/jpeg") && !type.equals("image/png"))) {
            throw new BizException(ErrorCode.INVALID_PARAM, "仅支持 JPEG/PNG 图片");
        }
    }

    private void validateAudio(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "音频不能为空");
        }
        if (file.getSize() > MAX_AUDIO_BYTES) {
            throw new BizException(ErrorCode.INVALID_PARAM, "音频不能超过 10MB");
        }
        String type = file.getContentType();
        if (type != null && !type.startsWith("audio/") && !type.equals("application/octet-stream")) {
            throw new BizException(ErrorCode.INVALID_PARAM, "仅支持音频文件");
        }
    }

    private String audioExtension(MultipartFile file) {
        String filename = file.getOriginalFilename();
        if (filename != null) {
            int dot = filename.lastIndexOf('.');
            if (dot >= 0 && dot < filename.length() - 1) {
                String ext = filename.substring(dot + 1).toLowerCase(Locale.ROOT);
                if (AUDIO_EXTENSIONS.contains(ext)) {
                    return ext;
                }
            }
        }
        String type = file.getContentType();
        if (type != null && type.contains("ogg")) {
            return "ogg";
        }
        if (type != null && type.contains("wav")) {
            return "wav";
        }
        return "webm";
    }

    private String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
