/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.adapter.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.assistant.adapter.web.sse.SseChatStreamSink;
import com.maas.assistant.app.service.SpecChatService;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.web.security.RequirePermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.concurrent.ExecutorService;

/** 镜像规约对话式编辑（SSE）。分层：adapter/web。 */
@Tag(name = "智伴-镜像规约对话")
@RestController
@RequestMapping("/api/v1/assistant")
public class AssistantSpecChatController {

    private static final Logger log = LoggerFactory.getLogger(AssistantSpecChatController.class);
    private static final long SSE_TIMEOUT_MS = 180_000L;

    private final SpecChatService service;
    private final ExecutorService chatExecutor;
    private final ObjectMapper objectMapper;

    public AssistantSpecChatController(SpecChatService service, ExecutorService assistantChatExecutor,
                                       ObjectMapper objectMapper) {
        this.service = service;
        this.chatExecutor = assistantChatExecutor;
        this.objectMapper = objectMapper;
    }

    /**
     * 规约对话请求。
     *
     * @param conversationId 会话 ID
     * @param message        修改要求
     * @param spec           当前规约
     * @param locale         语言
     */
    public record SpecChatRequest(Long conversationId, String message, String spec, String locale) {
    }

    @Operation(summary = "规约对话式编辑（SSE）")
    @RequirePermission(module = "assistant", action = "call")
    @PostMapping(value = "/spec-chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@Valid @RequestBody SpecChatRequest request) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        long tenantId = TenantContext.getTenantId();
        chatExecutor.submit(() -> {
            TenantContext.set(tenantId);
            SseChatStreamSink sink = new SseChatStreamSink(emitter, objectMapper);
            try {
                service.stream(request.conversationId(), request.message(), request.spec(),
                        request.locale(), sink);
            } catch (BizException ex) {
                sink.error(String.valueOf(ex.getErrorCode().code()), ex.getMessage());
            } catch (Exception ex) {
                log.error("[SPEC CHAT] stream failed", ex);
                sink.error("INTERNAL_ERROR", "服务异常");
            } finally {
                emitter.complete();
                TenantContext.clear();
            }
        });
        return emitter;
    }
}
