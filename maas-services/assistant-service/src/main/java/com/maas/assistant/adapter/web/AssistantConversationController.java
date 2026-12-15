/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.adapter.web;

import com.maas.assistant.adapter.web.dto.ChatRequest;
import com.maas.assistant.adapter.web.dto.ConversationCreateRequest;
import com.maas.assistant.adapter.web.dto.ConversationResponse;
import com.maas.assistant.adapter.web.dto.MessageResponse;
import com.maas.assistant.adapter.web.sse.SseChatStreamSink;
import com.maas.assistant.app.service.ChatService;
import com.maas.assistant.app.service.ConversationService;
import com.maas.assistant.domain.entity.Conversation;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.web.security.RequirePermission;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.concurrent.ExecutorService;

/**
 * 智伴会话与消息接口（含 SSE 流式对话）。
 *
 * <p>分层：adapter/web。SSE 在独立线程池执行并透传租户上下文。</p>
 */
@Tag(name = "智伴-会话")
@RestController
@RequestMapping("/api/v1/assistant")
public class AssistantConversationController {

    private static final Logger log = LoggerFactory.getLogger(AssistantConversationController.class);
    /** SSE 超时（毫秒）。 */
    private static final long SSE_TIMEOUT_MS = 180_000L;

    private final ConversationService conversationService;
    private final ChatService chatService;
    private final AssistantWebAssembler assembler;
    private final ExecutorService chatExecutor;
    private final ObjectMapper objectMapper;

    public AssistantConversationController(ConversationService conversationService,
                                           ChatService chatService,
                                           ExecutorService assistantChatExecutor,
                                           ObjectMapper objectMapper,
                                           AssistantWebAssembler assembler) {
        this.conversationService = conversationService;
        this.chatService = chatService;
        this.assembler = assembler;
        this.chatExecutor = assistantChatExecutor;
        this.objectMapper = objectMapper;
    }

    /**
     * 新建会话。
     *
     * @param request 创建请求
     * @return 会话视图
     */
    @Operation(summary = "新建智伴会话")
    @PostMapping("/conversations")
    public Result<ConversationResponse> create(@Valid @RequestBody ConversationCreateRequest request) {
        Conversation conversation = conversationService.create(request.title(), request.model());
        return Result.ok(assembler.toResponse(conversation));
    }

    /**
     * 会话分页。
     *
     * @param keyword 标题关键词，可空
     * @param from    起始时间，可空
     * @param to      结束时间，可空
     * @param page    页码
     * @param size    每页条数
     * @return 分页结果
     */
    @Operation(summary = "分页查询智伴会话")
    @GetMapping("/conversations")
    public Result<PageResult<ConversationResponse>> page(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime to,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size) {
        PageResult<Conversation> result = conversationService.list(keyword, from, to, page, size);
        List<ConversationResponse> records = result.records().stream()
                .map(assembler::toResponse).toList();
        return Result.ok(PageResult.of(result.page(), result.size(), result.total(), records));
    }

    /**
     * 删除会话（软删）。
     *
     * @param id 会话 ID
     * @return 空结果
     */
    @Operation(summary = "删除智伴会话")
    @DeleteMapping("/conversations/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        conversationService.delete(id);
        return Result.ok();
    }

    /**
     * 加载会话消息（某条之前，升序）。
     *
     * @param id       会话 ID
     * @param beforeId 起始消息 ID（不含），可空
     * @param size     条数
     * @return 消息列表
     */
    @Operation(summary = "加载智伴会话消息")
    @GetMapping("/conversations/{id}/messages")
    public Result<List<MessageResponse>> messages(
            @PathVariable Long id,
            @RequestParam(required = false) Long beforeId,
            @RequestParam(defaultValue = "30") int size) {
        List<MessageResponse> messages = conversationService.messages(id, beforeId, size).stream()
                .map(assembler::toResponse).toList();
        return Result.ok(messages);
    }

    /**
     * 发送消息并以 SSE 流式返回。
     *
     * @param id      会话 ID
     * @param request 消息请求
     * @return SSE 发射器
     */
    @Operation(summary = "智伴流式对话（SSE）")
    @RequirePermission(module = "assistant", action = "call")
    @PostMapping(value = "/conversations/{id}/messages", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable Long id, @Valid @RequestBody ChatRequest request) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        long tenantId = TenantContext.getTenantId();
        String content = request.content();
        String page = request.page();
        String contextJson = request.context() == null ? null : request.context().toString();
        String module = request.context() == null || request.context().path("module").isMissingNode()
                ? null : request.context().path("module").asText(null);
        String locale = request.locale();
        chatExecutor.submit(() -> runStream(id, content, page, contextJson, locale, module,
                tenantId, emitter));
        return emitter;
    }

    /** 在工作线程中执行流式对话（透传租户上下文，结束完成 emitter）。 */
    private void runStream(Long id, String content, String page, String contextJson, String locale,
                           String module, long tenantId, SseEmitter emitter) {
        TenantContext.set(tenantId);
        SseChatStreamSink sink = new SseChatStreamSink(emitter, objectMapper);
        try {
            chatService.stream(id, content, page, contextJson, locale, module, sink);
        } catch (BizException ex) {
            sink.error(String.valueOf(ex.getErrorCode().code()), ex.getMessage());
        } catch (Exception ex) {
            log.error("[ASSISTANT] stream failed conversation={}", id, ex);
            sink.error("INTERNAL_ERROR", "服务异常");
        } finally {
            emitter.complete();
            TenantContext.clear();
        }
    }
}
