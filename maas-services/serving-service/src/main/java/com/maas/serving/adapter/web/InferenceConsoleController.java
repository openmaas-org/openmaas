/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.common.web.security.UserContext;
import com.maas.serving.adapter.web.dto.InferenceChatRequest;
import com.maas.serving.app.service.ConsoleQuotaService;
import com.maas.serving.app.service.InferenceChatService;
import com.maas.serving.domain.port.ModelServiceAuditPort;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 模型体验平台会话对话接口。
 *
 * <p>分层：adapter/web。走网关 JWT 鉴权与 inference:read 权限，不要求端点 API Key；
 * 与外部 `/api/v1/inference/chat` 的 API Key 通道隔离。</p>
 */
@Tag(name = "模型体验会话", description = "平台登录会话直接调用推理端点")
@RestController
@RequestMapping("/api/v1/inference/console")
@RequirePermission(module = "inference", action = "read")
public class InferenceConsoleController {

    private final InferenceChatService chatService;
    private final ConsoleQuotaService quotaService;
    private final ModelServiceAuditPort auditClient;

    public InferenceConsoleController(InferenceChatService chatService,
                                      ConsoleQuotaService quotaService,
                                      ModelServiceAuditPort auditClient) {
        this.chatService = chatService;
        this.quotaService = quotaService;
        this.auditClient = auditClient;
    }

    /**
     * 平台会话对话。
     *
     * @param request 对话请求
     * @return 运行时响应或 SSE
     */
    @Operation(summary = "平台会话对话", description = "JWT + inference:read；不要求端点 API Key")
    @PostMapping("/chat")
    public Object chat(@Valid @RequestBody InferenceChatRequest request) {
        quotaService.checkAndConsume(0);
        UserContext context = UserContext.get();
        Long tenantId = context == null ? 0L : context.getTenantId();
        String userId = context == null ? null : context.getUserId();
        String username = context == null ? null : context.getUsername();
        auditClient.recordForUser(tenantId, userId, username, "chat.start", "model-service",
                auditResourceId(request), startDetail(request));
        if (Boolean.TRUE.equals(request.stream())) {
            return stream(request, tenantId, userId, username);
        }
        try {
            JsonNode result = chatService.chatConsole(request);
            long tokens = totalTokens(result);
            quotaService.addTokens(tenantId, userId, tokens);
            Map<String, Object> detail = startDetail(request);
            detail.put("tokens", tokens);
            detail.put("status", "succeeded");
            auditClient.recordForUser(tenantId, userId, username, "chat.complete",
                    "model-service", auditResourceId(request), detail);
            return Result.ok(result);
        } catch (Exception ex) {
            Map<String, Object> detail = startDetail(request);
            detail.put("status", "failed");
            detail.put("error", ex.getMessage());
            auditClient.recordForUser(tenantId, userId, username, "chat.fail",
                    "model-service", auditResourceId(request), detail);
            throw ex;
        }
    }

    private Object stream(InferenceChatRequest request, Long tenantId, String userId,
                          String username) {
        try {
            return chatService.streamConsole(request, new InferenceChatService.ConsoleStreamObserver() {
                @Override
                public void onComplete(int promptTokens, int completionTokens) {
                    long tokens = (long) promptTokens + completionTokens;
                    quotaService.addTokens(tenantId, userId, tokens);
                    Map<String, Object> detail = startDetail(request);
                    detail.put("promptTokens", promptTokens);
                    detail.put("completionTokens", completionTokens);
                    detail.put("status", "succeeded");
                    auditClient.recordForUser(tenantId, userId, username, "chat.complete",
                            "model-service", auditResourceId(request), detail);
                }

                @Override
                public void onError(String message) {
                    boolean cancelled = message != null
                            && (message.toLowerCase().contains("cancel")
                            || message.toLowerCase().contains("disconnect"));
                    Map<String, Object> detail = startDetail(request);
                    detail.put("status", cancelled ? "cancelled" : "failed");
                    detail.put("error", message);
                    auditClient.recordForUser(tenantId, userId, username,
                            cancelled ? "chat.cancel" : "chat.fail", "model-service",
                            auditResourceId(request), detail);
                }
            });
        } catch (Exception ex) {
            Map<String, Object> detail = startDetail(request);
            detail.put("status", "failed");
            detail.put("error", ex.getMessage());
            auditClient.recordForUser(tenantId, userId, username, "chat.fail",
                    "model-service", auditResourceId(request), detail);
            throw ex;
        }
    }

    private static Map<String, Object> startDetail(InferenceChatRequest request) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("endpointId", request.endpointId());
        detail.put("routeId", request.routeId());
        detail.put("sessionId", request.sessionId());
        detail.put("stream", Boolean.TRUE.equals(request.stream()));
        detail.put("model", request.model() == null ? "" : request.model());
        detail.put("inputChars", String.valueOf(request.messages()).length());
        return detail;
    }

    private static String auditResourceId(InferenceChatRequest request) {
        return request.routeId() != null
                ? String.valueOf(request.routeId())
                : String.valueOf(request.endpointId());
    }

    private static long totalTokens(JsonNode result) {
        JsonNode usage = result == null ? null : result.path("usage");
        if (usage == null || usage.isMissingNode()) {
            return 0L;
        }
        long total = usage.path("total_tokens").asLong(0L);
        if (total > 0) {
            return total;
        }
        return usage.path("prompt_tokens").asLong(0L)
                + usage.path("completion_tokens").asLong(0L);
    }
}
