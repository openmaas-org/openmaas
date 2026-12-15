/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.app.service;

import com.maas.assistant.adapter.web.dto.ModelConfigRequest;
import com.maas.assistant.app.port.ChatStreamSink;
import com.maas.assistant.app.port.LlmClient;
import com.maas.assistant.app.port.LlmMessage;
import com.maas.assistant.app.port.LlmOptions;
import com.maas.assistant.app.port.LlmResult;
import com.maas.assistant.domain.entity.Conversation;
import com.maas.assistant.domain.entity.Message;
import com.maas.assistant.domain.repository.MessageRepository;
import com.maas.common.core.tenant.TenantContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 流式对话测试：mock LlmClient，校验 SSE 事件顺序（meta→delta→done）与消息落库。
 */
@SpringBootTest
@Testcontainers
class ChatSseTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_chat").withUsername("maas").withPassword("maas");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        String url = POSTGRES.getJdbcUrl();
        registry.add("spring.datasource.url", () ->
                url.contains("?") ? url + "&stringtype=unspecified&currentSchema=assistant"
                        : url + "?stringtype=unspecified&currentSchema=assistant");
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("maas.assistant.secret", () -> "test-secret");
    }

    @Autowired
    private ConversationService conversationService;

    @Autowired
    private ChatService chatService;

    @Autowired
    private MessageRepository messageRepository;

    @Autowired
    private ModelConfigService modelConfigService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("流式对话：事件顺序 + 用户/助手消息落库 + 标题生成")
    void streamPersistsAndEmitsEvents() {
        TenantContext.set(0L);
        try {
            modelConfigService.save(new ModelConfigRequest(null, "https://example.test/v1",
                    "sk-test-123456", "fake-model", 0.7, 256, true));
            Conversation conversation = conversationService.create(null, null);
            RecordingSink sink = new RecordingSink();
            FakeLlmConfig.CAPTURED.clear();
            chatService.stream(conversation.getId(), "你好，介绍一下 LoRA", "gpu",
                    "{\"module\":\"gpu\",\"vramUsedPercent\":91}", "zh-CN", "gpu", sink);

            // 上下文：system 提示前置 + 快照落库
            assertEquals("system", FakeLlmConfig.CAPTURED.get(0).role());
            assertTrue(FakeLlmConfig.CAPTURED.get(0).content().contains("gpu"));
            // 知识库注入：gpu 模块种子命中 + 参考来源回传
            assertTrue(FakeLlmConfig.CAPTURED.get(0).content().contains("知识库"));
            assertTrue(sink.references.size() > 0);
            assertEquals("gpu-overview", sink.references.get(0).slug());
            Integer snapshots = jdbc.queryForObject(
                    "SELECT count(*) FROM context_snapshot WHERE conversation_id=?",
                    Integer.class, conversation.getId());
            assertEquals(1, snapshots);

            assertEquals(List.of("meta", "delta", "delta", "done"), sink.events);
            assertTrue(sink.answer.toString().contains("hello world"));
            assertEquals("你好，介绍一下 LoRA",
                    conversationService.list(null, null, null, 1, 10).records().get(0).getTitle());

            List<Message> messages = messageRepository.listRecent(conversation.getId(), 10);
            assertEquals(2, messages.size());
            assertEquals(Message.ROLE_USER, messages.get(0).getRole());
            assertEquals(Message.ROLE_ASSISTANT, messages.get(1).getRole());
            assertEquals("hello world", messages.get(1).getContent());
            assertEquals(3, messages.get(1).getPromptTokens());
            assertEquals(2, messages.get(1).getCompletionTokens());
        } finally {
            TenantContext.clear();
        }
    }

    /** 记录事件的测试 Sink。 */
    static class RecordingSink implements ChatStreamSink {

        final List<String> events = new ArrayList<>();
        final StringBuilder answer = new StringBuilder();
        List<ChatStreamSink.Reference> references = new ArrayList<>();

        @Override
        public void meta(Long messageId, Long conversationId) {
            events.add("meta");
        }

        @Override
        public void delta(String content) {
            events.add("delta");
            answer.append(content);
        }

        @Override
        public void done(Long messageId, int promptTokens, int completionTokens, long latencyMs,
                         List<ChatStreamSink.Reference> refs) {
            events.add("done");
            references = refs == null ? new ArrayList<>() : refs;
        }

        @Override
        public void error(String code, String message) {
            events.add("error");
        }
    }

    /** 假 LlmClient：固定输出 "hello world"。 */
    @TestConfiguration
    static class FakeLlmConfig {

        /** 最近一次调用捕获的消息（供断言 system 提示）。 */
        static final List<LlmMessage> CAPTURED = new ArrayList<>();

        @Bean
        @Primary
        LlmClient fakeLlmClient() {
            return new LlmClient() {
                @Override
                public LlmResult stream(List<LlmMessage> messages, LlmOptions options,
                                        Consumer<String> onDelta) {
                    CAPTURED.clear();
                    CAPTURED.addAll(messages);
                    onDelta.accept("hello ");
                    onDelta.accept("world");
                    return new LlmResult(3, 2, 10);
                }
            };
        }
    }
}
