/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web;

import com.maas.chat.adapter.web.sse.ChatEventHub;
import com.maas.chat.app.service.ChatConversationService;
import com.maas.chat.app.service.ChatEventService;
import com.maas.chat.app.support.CurrentUser;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** 会话级 SSE 事件流。 */
@Tag(name = "对话-SSE")
@RestController
@RequestMapping("/api/v1/chat")
public class ChatEventController {

    private static final long SSE_TIMEOUT_MS = 30 * 60 * 1000L;

    private final ChatConversationService conversationService;
    private final ChatEventService eventService;
    private final ChatEventHub eventHub;

    public ChatEventController(ChatConversationService conversationService,
                               ChatEventService eventService,
                               ChatEventHub eventHub) {
        this.conversationService = conversationService;
        this.eventService = eventService;
        this.eventHub = eventHub;
    }

    /**
     * 订阅会话事件。
     *
     * @param id          会话 ID
     * @param lastEventId Last-Event-ID 头
     * @param afterSeq    查询参数降级
     * @return SSE emitter
     */
    @Operation(summary = "订阅会话事件（SSE）")
    @GetMapping("/conversations/{id}/events")
    public ResponseEntity<SseEmitter> events(@PathVariable long id,
                                             @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId,
                                             @RequestParam(value = "lastEventId", required = false) Long afterSeq) {
        long tenantId = TenantContext.getTenantId();
        long userId = CurrentUser.requireUserId();
        try {
            conversationService.require(tenantId, userId, id);
        } catch (BizException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        Long since = parseSeq(lastEventId, afterSeq);
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        eventHub.subscribe(id, since, emitter,
                seq -> eventService.eventsAfter(tenantId, id, seq == null ? 0 : seq), userId);
        return ResponseEntity.ok(emitter);
    }

    private Long parseSeq(String header, Long query) {
        if (query != null && query > 0) {
            return query;
        }
        if (header == null || header.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(header.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
