/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.maas.chat.infrastructure.persistence.mapper.ConversationMapper;
import com.maas.chat.infrastructure.persistence.mapper.MessageMapper;
import com.maas.chat.infrastructure.persistence.po.AttachmentPO;
import com.maas.chat.infrastructure.persistence.po.ConversationPO;
import com.maas.chat.infrastructure.persistence.po.MessagePO;
import com.maas.common.core.exception.BizException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.multipart.MultipartFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 真人语音消息单元测试。 */
@ExtendWith(MockitoExtension.class)
class ChatHumanMediaServiceTest {

    @Mock
    private ChatConversationService conversationService;
    @Mock
    private ConversationMapper conversationMapper;
    @Mock
    private MessageMapper messageMapper;
    @Mock
    private ChatAttachmentService attachmentService;
    @Mock
    private ChatSpeechService speechService;
    @Mock
    private ChatEventService eventService;
    @Mock
    private MultipartFile file;

    @InjectMocks
    private ChatHumanMediaService service;

    @Test
    void voiceStoresOriginalAndTranscript() throws Exception {
        stubHumanVoice("你好，世界");
        when(attachmentService.storeOriginal(eq(0L), eq(8L), any(), eq("audio/webm"), eq("webm")))
                .thenReturn(attachment());
        when(conversationMapper.nextMessageSeq(8L, 0L)).thenReturn(1L);
        when(messageMapper.insert(any(MessagePO.class))).thenAnswer(invocation -> {
            ((MessagePO) invocation.getArgument(0)).setId(9001L);
            return 1;
        });

        service.sendVoice(0L, 11L, 8L, file, "zh-CN");

        ArgumentCaptor<MessagePO> captor = ArgumentCaptor.forClass(MessagePO.class);
        verify(messageMapper).insert(captor.capture());
        MessagePO message = captor.getValue();
        assertEquals("你好，世界", message.getContent());
        assertEquals("HUMAN", message.getGeneratedBy());
        assertTrue(message.getSuccess());
        assertEquals("sent", message.getDeliveryStatus());
        verify(attachmentService).attachToMessage(7001L, 9001L, 0L);
        verify(eventService).append(eq(0L), eq(8L), eq(null), eq("message.completed"),
                eq(null), eq(9001L), any());
    }

    @Test
    void asrFailureKeepsAudioMessage() throws Exception {
        stubHumanVoice(null);
        when(attachmentService.storeOriginal(eq(0L), eq(8L), any(), eq("audio/webm"), eq("webm")))
                .thenReturn(attachment());
        when(conversationMapper.nextMessageSeq(8L, 0L)).thenReturn(1L);
        when(messageMapper.insert(any(MessagePO.class))).thenAnswer(invocation -> {
            ((MessagePO) invocation.getArgument(0)).setId(9001L);
            return 1;
        });

        service.sendVoice(0L, 11L, 8L, file, "zh-CN");

        ArgumentCaptor<MessagePO> captor = ArgumentCaptor.forClass(MessagePO.class);
        verify(messageMapper).insert(captor.capture());
        MessagePO message = captor.getValue();
        assertEquals("", message.getContent());
        assertFalse(message.getSuccess());
        assertTrue(message.getErrorMessage().contains("语音转写失败"));
        verify(attachmentService).attachToMessage(7001L, 9001L, 0L);
    }

    @Test
    void voiceRejectsBotConversation() throws Exception {
        ConversationPO conversation = new ConversationPO();
        conversation.setId(8L);
        conversation.setKind("BOT");
        conversation.setOwnerUserId(11L);
        when(conversationService.require(0L, 11L, 8L)).thenReturn(conversation);

        assertThrows(BizException.class, () -> service.sendVoice(0L, 11L, 8L, file, "zh-CN"));

        verify(attachmentService, never()).storeOriginal(anyLong(), anyLong(), any(), any(), any());
    }

    private void stubHumanVoice(String transcript) throws Exception {
        ConversationPO conversation = new ConversationPO();
        conversation.setId(8L);
        conversation.setKind("HUMAN");
        conversation.setOwnerUserId(11L);
        conversation.setHumanParticipantId(21L);
        conversation.setPeerParticipantId(22L);
        when(conversationService.require(0L, 11L, 8L)).thenReturn(conversation);
        when(file.isEmpty()).thenReturn(false);
        when(file.getSize()).thenReturn(100L);
        when(file.getContentType()).thenReturn("audio/webm");
        when(file.getOriginalFilename()).thenReturn("voice.webm");
        when(file.getBytes()).thenReturn(new byte[]{1, 2, 3});
        if (transcript == null) {
            when(speechService.transcribe(any(), eq("voice.webm"), eq("audio/webm"),
                    eq("zh-CN"), eq(0L), eq(11L), any())).thenThrow(
                    new ChatSpeechService.ChatSpeechException("ASR down"));
        } else {
            when(speechService.transcribe(any(), eq("voice.webm"), eq("audio/webm"),
                    eq("zh-CN"), eq(0L), eq(11L), any())).thenReturn(transcript);
        }
    }

    private AttachmentPO attachment() {
        AttachmentPO attachment = new AttachmentPO();
        attachment.setId(7001L);
        attachment.setKind("AUDIO_ORIGINAL");
        attachment.setSegmentIndex(0);
        attachment.setContentType("audio/webm");
        attachment.setBytes(3L);
        return attachment;
    }
}
