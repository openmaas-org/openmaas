/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.adapter.web.sse;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.assistant.app.port.ChatStreamSink;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;

/**
 * {@link ChatStreamSink} 的 SSE 适配器。
 *
 * <p>分层：adapter/web/sse。事件名：meta/delta/done/error，数据为 JSON 文本。</p>
 */
public class SseChatStreamSink implements ChatStreamSink {

    private static final Logger log = LoggerFactory.getLogger(SseChatStreamSink.class);

    private final SseEmitter emitter;
    private final ObjectMapper objectMapper;

    public SseChatStreamSink(SseEmitter emitter, ObjectMapper objectMapper) {
        this.emitter = emitter;
        this.objectMapper = objectMapper;
    }

    @Override
    public void meta(Long messageId, Long conversationId) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("messageId", messageId);
        node.put("conversationId", conversationId);
        send("meta", node);
    }

    @Override
    public void delta(String content) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("content", content);
        send("delta", node);
    }

    @Override
    public void done(Long messageId, int promptTokens, int completionTokens, long latencyMs,
                     List<Reference> references) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("messageId", messageId);
        node.put("promptTokens", promptTokens);
        node.put("completionTokens", completionTokens);
        node.put("latencyMs", latencyMs);
        if (references != null && !references.isEmpty()) {
            com.fasterxml.jackson.databind.node.ArrayNode array = node.putArray("references");
            for (Reference ref : references) {
                ObjectNode item = array.addObject();
                item.put("slug", ref.slug());
                item.put("title", ref.title());
            }
        }
        send("done", node);
    }

    @Override
    public void error(String code, String message) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("code", code);
        node.put("message", message);
        send("error", node);
    }

    /** 发送一个 SSE 事件；客户端已断开时记录并忽略。 */
    private void send(String event, ObjectNode data) {
        try {
            emitter.send(SseEmitter.event().name(event)
                    .data(objectMapper.writeValueAsString(data)));
        } catch (IOException | IllegalStateException ex) {
            log.debug("[ASSISTANT] sse send failed event={}: {}", event, ex.getMessage());
        }
    }
}
