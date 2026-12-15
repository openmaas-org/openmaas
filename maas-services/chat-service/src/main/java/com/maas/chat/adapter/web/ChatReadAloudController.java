/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web;

import com.maas.chat.adapter.web.dto.AttachmentView;
import com.maas.chat.app.service.ChatReadAloudService;
import com.maas.chat.app.support.CurrentUser;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.http.MediaType;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** 消息手动朗读入口。 */
@Tag(name = "对话-朗读")
@RestController
@RequestMapping("/api/v1/chat")
public class ChatReadAloudController {

    private static final long STREAM_TIMEOUT_MS = 300_000L;

    private final ChatReadAloudService readAloudService;
    private final ThreadPoolTaskExecutor executor;

    public ChatReadAloudController(ChatReadAloudService readAloudService,
                                   @org.springframework.beans.factory.annotation.Qualifier("chatTurnExecutor")
                                   ThreadPoolTaskExecutor executor) {
        this.readAloudService = readAloudService;
        this.executor = executor;
    }

    /**
     * 合成当前消息的私有 TTS 音频。
     *
     * @param id        会话 ID
     * @param messageId 消息 ID
     * @param request   请求
     * @return 当前用户可见的附件
     */
    @Operation(summary = "朗读消息")
    @PostMapping("/conversations/{id}/messages/{messageId}/tts")
    public Result<List<AttachmentView>> read(@PathVariable long id,
                                             @PathVariable long messageId,
                                             @Valid @RequestBody ReadAloudRequest request) {
        long tenantId = TenantContext.getTenantId();
        return Result.ok(readAloudService.read(tenantId, CurrentUser.requireUserId(),
                id, messageId, request.text(), request.voiceId(), request.speed()));
    }

    /**
     * 流式朗读：按段推送私有 TTS 附件。
     *
     * @param id        会话 ID
     * @param messageId 消息 ID
     * @param request   请求
     * @return SSE
     */
    @Operation(summary = "流式朗读消息")
    @PostMapping(value = "/conversations/{id}/messages/{messageId}/tts/stream",
            produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable long id, @PathVariable long messageId,
                             @Valid @RequestBody ReadAloudRequest request) {
        long tenantId = TenantContext.getTenantId();
        long userId = CurrentUser.requireUserId();
        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT_MS);
        executor.execute(() -> streamAsync(emitter, tenantId, userId, id, messageId, request));
        return emitter;
    }

    private void streamAsync(SseEmitter emitter, long tenantId, long userId, long conversationId,
                             long messageId, ReadAloudRequest request) {
        try {
            readAloudService.stream(tenantId, userId, conversationId, messageId,
                    request.text(), request.voiceId(), request.speed(),
                    segment -> send(emitter, "segment", segment),
                    (index, message) -> send(emitter, "segment-failed",
                            Map.of("index", index, "message", message)));
            send(emitter, "completed", Map.of("messageId", messageId));
            emitter.complete();
        } catch (BizException ex) {
            send(emitter, "failed", Map.of("message", ex.getMessage()));
            emitter.complete();
        } catch (Exception ex) {
            send(emitter, "failed", Map.of("message",
                    ex.getMessage() == null ? "朗读失败" : ex.getMessage()));
            emitter.complete();
        }
    }

    private void send(SseEmitter emitter, String event, Object data) {
        try {
            emitter.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
        } catch (IOException ex) {
            throw new IllegalStateException("SSE 连接已关闭", ex);
        }
    }

    /** 朗读请求。 */
    public record ReadAloudRequest(
            @NotBlank @Size(max = 8000) String text,
            @Size(max = 64) String voiceId,
            @DecimalMin("0.7") @DecimalMax("1.3") BigDecimal speed) {
    }
}
