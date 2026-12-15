/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.maas.chat.adapter.web.dto.TurnRequest;
import com.maas.chat.adapter.web.dto.TurnResponse;
import com.maas.chat.adapter.web.dto.VoiceTurnResponse;
import com.maas.chat.infrastructure.persistence.po.AttachmentPO;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** 语音消息：存储原始音频 → ASR → 文本 turn。 */
@Service
public class ChatVoiceService {

    private static final Set<String> AUDIO_EXTENSIONS = Set.of(
            "webm", "wav", "mp3", "m4a", "ogg", "flac");
    private static final long MAX_BYTES = 10L * 1024 * 1024;

    private final ChatConversationService conversationService;
    private final ChatAttachmentService attachmentService;
    private final ChatSpeechService speechService;
    private final ChatTurnService turnService;

    public ChatVoiceService(ChatConversationService conversationService,
                            ChatAttachmentService attachmentService,
                            ChatSpeechService speechService,
                            ChatTurnService turnService) {
        this.conversationService = conversationService;
        this.attachmentService = attachmentService;
        this.speechService = speechService;
        this.turnService = turnService;
    }

    /**
     * 提交语音消息。
     *
     * @param tenantId       租户 ID
     * @param userId         用户 ID
     * @param conversationId 会话 ID
     * @param file           音频
     * @param voiceReply     是否语音回复
     * @param clientMsgId    客户端幂等 ID
     * @param language       语音识别语言
     * @return 202 响应
     */
    public VoiceTurnResponse submit(long tenantId, long userId, long conversationId,
                                    MultipartFile file, boolean voiceReply, String clientMsgId,
                                    String language) {
        conversationService.require(tenantId, userId, conversationId);
        validate(file);
        String extension = extension(file);
        String contentType = file.getContentType() == null ? "audio/webm" : file.getContentType();
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "读取音频失败");
        }
        String msgId = clientMsgId == null || clientMsgId.isBlank()
                ? UUID.randomUUID().toString() : clientMsgId;
        AttachmentPO attachment = attachmentService.storeOriginal(
                tenantId, conversationId, bytes, contentType, extension);
        try {
            String transcript = speechService.transcribe(bytes, "voice." + extension, contentType,
                    language == null || language.isBlank() ? "zh-CN" : language,
                    tenantId, userId, "chat-asr-" + conversationId + "-" + msgId);
            TurnResponse turn = turnService.submit(tenantId, userId, conversationId,
                    new TurnRequest(transcript, msgId, language), voiceReply, attachment.getId());
            return new VoiceTurnResponse(turn.turnId(), turn.userMessageId(),
                    turn.assistantMessageId(), transcript, attachment.getId());
        } catch (ChatSpeechService.ChatSpeechException ex) {
            attachmentService.delete(attachment);
            throw new BizException(ErrorCode.MODEL_SERVICE_UPSTREAM_ERROR, ex.getMessage());
        } catch (RuntimeException ex) {
            attachmentService.delete(attachment);
            throw ex;
        }
    }

    private void validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "音频不能为空");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new BizException(ErrorCode.INVALID_PARAM, "音频不能超过 10MB");
        }
    }

    private String extension(MultipartFile file) {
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
}
