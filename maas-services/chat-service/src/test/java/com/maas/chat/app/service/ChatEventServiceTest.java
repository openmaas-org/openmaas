/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.chat.app.port.ChatEventPublisher;
import com.maas.chat.infrastructure.persistence.mapper.ConversationMapper;
import com.maas.chat.infrastructure.persistence.mapper.TurnEventMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 会话已删除时事件写入应安全跳过。 */
@ExtendWith(MockitoExtension.class)
class ChatEventServiceTest {

    @Mock
    private ConversationMapper conversationMapper;

    @Mock
    private TurnEventMapper eventMapper;

    @Mock
    private ChatEventPublisher publisher;

    @Test
    void skipsAppendWhenConversationMissing() {
        when(conversationMapper.nextEventSeq(42L, 0L)).thenReturn(null);
        ChatEventService service = new ChatEventService(conversationMapper, eventMapper,
                publisher, new ObjectMapper());

        assertNull(service.append(0L, 42L, null, "delegation.failed", null, null, Map.of()));
        verifyNoInteractions(eventMapper, publisher);
    }
}
