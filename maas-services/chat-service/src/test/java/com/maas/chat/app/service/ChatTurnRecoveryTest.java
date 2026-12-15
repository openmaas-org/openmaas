/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.maas.chat.app.port.ChatLlmClient;
import com.maas.chat.infrastructure.persistence.mapper.AttachmentMapper;
import com.maas.chat.infrastructure.persistence.mapper.ConversationMapper;
import com.maas.chat.infrastructure.persistence.mapper.MessageMapper;
import com.maas.chat.infrastructure.persistence.mapper.TurnMapper;
import com.maas.chat.infrastructure.persistence.po.MessagePO;
import com.maas.chat.infrastructure.persistence.po.TurnPO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

/** 服务重启后孤儿 turn 应自动失败，避免永久阻塞会话。 */
@ExtendWith(MockitoExtension.class)
class ChatTurnRecoveryTest {

    @Mock private ConversationMapper conversationMapper;
    @Mock private MessageMapper messageMapper;
    @Mock private TurnMapper turnMapper;
    @Mock private AttachmentMapper attachmentMapper;
    @Mock private ChatParticipantService participantService;
    @Mock private ChatEventService eventService;
    @Mock private ChatLlmClient llmClient;
    @Mock private ChatModelProfileService modelProfileService;
    @Mock private ChatPreferenceService preferenceService;
    @Mock private ChatSpeechService speechService;
    @Mock private ChatAttachmentService attachmentService;
    @Mock private TransactionTemplate transactionTemplate;
    @Mock private ThreadPoolTaskExecutor executor;
    @Mock private ApplicationEventPublisher eventPublisher;

    @Test
    void failsOrphanedRunningTurnOnStartup() {
        TurnPO turn = new TurnPO();
        turn.setId(5L);
        turn.setTenantId(0L);
        turn.setConversationId(1L);
        turn.setUserMessageId(10L);
        turn.setAssistantMessageId(11L);
        turn.setStatus("running");
        turn.setStage("llm");
        MessagePO assistant = new MessagePO();
        assistant.setId(11L);
        assistant.setStatus("streaming");
        when(turnMapper.selectList(any())).thenReturn(List.of(turn));
        when(turnMapper.selectById(5L)).thenReturn(turn);
        when(messageMapper.selectById(11L)).thenReturn(assistant);
        doAnswer(invocation -> {
            Consumer<org.springframework.transaction.TransactionStatus> action =
                    invocation.getArgument(0);
            action.accept(null);
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());

        ChatTurnService service = new ChatTurnService(conversationMapper, messageMapper, turnMapper,
                attachmentMapper, participantService, eventService, llmClient, modelProfileService,
                preferenceService, speechService, attachmentService, transactionTemplate, executor, 20, 5,
                eventPublisher);
        service.recoverOrphanedTurnsOnStartup();

        assertEquals("failed", turn.getStatus());
        assertEquals("CHAT_TURN_ORPHANED", turn.getErrorCode());
        assertEquals("failed", assistant.getStatus());
    }
}
