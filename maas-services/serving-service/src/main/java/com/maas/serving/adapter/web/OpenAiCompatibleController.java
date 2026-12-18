/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web;

import com.maas.serving.adapter.web.dto.OpenAiChatCompletionRequest;
import com.maas.serving.adapter.web.dto.OpenAiModelListResponse;
import com.maas.serving.adapter.web.dto.OpenAiModelResponse;
import com.maas.serving.app.dto.OpenAiChatCommand;
import com.maas.serving.app.service.OpenAiCompatibleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 独立 OpenAI 兼容入口。
 *
 * <p>分层：adapter/web。使用租户级推理 API Key 认证，通过 model 别名解析端点/路由；
 * 不复用平台 JWT 鉴权。</p>
 */
@Tag(name = "OpenAI 兼容入口", description = "标准 /v1/chat/completions 与 /v1/models")
@RestController
@RequestMapping("/v1")
public class OpenAiCompatibleController {

    private final OpenAiCompatibleService service;

    public OpenAiCompatibleController(OpenAiCompatibleService service) {
        this.service = service;
    }

    /**
     * 查询当前 Key 可见的模型列表。
     *
     * @param authorization Authorization Bearer 头
     * @param apiKey        X-API-Key 备用头
     * @return OpenAI 模型列表
     */
    @Operation(summary = "OpenAI 模型列表")
    @GetMapping("/models")
    public OpenAiModelListResponse models(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "X-API-Key", required = false) String apiKey) {
        List<OpenAiModelListResponse.OpenAiModelObject> data = service.models(extractKey(authorization, apiKey))
                .stream()
                .map(item -> new OpenAiModelListResponse.OpenAiModelObject(
                        item.id(), "model", item.created(), item.ownedBy()))
                .toList();
        return OpenAiModelListResponse.of(data);
    }

    /**
     * 查询单个可见模型。
     *
     * @param authorization Authorization Bearer 头
     * @param apiKey        X-API-Key 备用头
     * @param model         模型别名
     * @return 模型对象
     */
    @Operation(summary = "OpenAI 查询单个模型")
    @GetMapping("/models/{*model}")
    public OpenAiModelResponse model(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "X-API-Key", required = false) String apiKey,
            @PathVariable String model) {
        OpenAiCompatibleService.ModelEntry entry = service.model(
                extractKey(authorization, apiKey), stripLeadingSlash(model));
        return new OpenAiModelResponse(entry.id(), "model", entry.created(), entry.ownedBy());
    }

    /**
     * Chat Completions（非流式 JSON / 流式 SSE）。
     *
     * @param authorization Authorization Bearer 头
     * @param apiKey        X-API-Key 备用头
     * @param sessionId     可选会话 ID（路由 sticky）
     * @param request       OpenAI 请求体
     * @return 运行时响应或 SseEmitter
     */
    @Operation(summary = "OpenAI Chat Completions")
    @PostMapping("/chat/completions")
    public Object chat(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "X-API-Key", required = false) String apiKey,
            @RequestHeader(value = "X-MaaS-Session-Id", required = false) String sessionId,
            @RequestBody OpenAiChatCompletionRequest request) {
        OpenAiChatCommand command = new OpenAiChatCommand(
                request.model(), request.messages(), request.stream(), request.maxTokens(),
                request.temperature(), request.topP(), request.seed(), request.user());
        String key = extractKey(authorization, apiKey);
        if (Boolean.TRUE.equals(request.stream())) {
            return service.stream(key, command, sessionId);
        }
        return service.chat(key, command, sessionId);
    }

    private static String extractKey(String authorization, String apiKey) {
        if (authorization != null && authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return authorization.substring(7).trim();
        }
        return apiKey;
    }

    private static String stripLeadingSlash(String model) {
        return model != null && model.startsWith("/") ? model.substring(1) : model;
    }
}
