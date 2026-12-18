/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.serving.adapter.web.dto.InferenceChatRequest;
import com.maas.serving.app.dto.OpenAiChatCommand;
import com.maas.serving.app.support.InferenceOpenAiSupport;
import com.maas.serving.domain.entity.InferenceModelAlias;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * OpenAI 兼容入口服务。
 *
 * <p>分层：app。认证租户级 Key、按 model alias 解析端点/路由，再复用推理转发服务。</p>
 */
@Service
public class OpenAiCompatibleService {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleService.class);
    private static final String OWNER = "maas";

    private final InferenceApiKeyService apiKeyService;
    private final InferenceModelAliasService aliasService;
    private final InferenceChatService chatService;

    public OpenAiCompatibleService(InferenceApiKeyService apiKeyService,
                                   InferenceModelAliasService aliasService,
                                   InferenceChatService chatService) {
        this.apiKeyService = apiKeyService;
        this.aliasService = aliasService;
        this.chatService = chatService;
    }

    /**
     * 查询当前 Key 可见的逻辑模型列表。
     *
     * @param rawKey 明文 API Key
     * @return 模型列表
     */
    public List<ModelEntry> models(String rawKey) {
        InferenceApiKeyService.Principal principal = apiKeyService.authenticate(rawKey);
        return withTenant(principal.tenantId(), () -> aliasService.list().stream()
                .filter(InferenceModelAlias::isEnabled)
                .filter(alias -> principal.allows(alias.getAlias()))
                .map(this::toEntry)
                .toList());
    }

    /**
     * 查询单个可见逻辑模型。
     *
     * @param rawKey 明文 API Key
     * @param model  模型别名
     * @return 模型信息
     */
    public ModelEntry model(String rawKey, String model) {
        InferenceApiKeyService.Principal principal = apiKeyService.authenticate(rawKey);
        String alias = InferenceOpenAiSupport.normalizeAlias(model);
        apiKeyService.requireAllowed(principal, alias);
        return withTenant(principal.tenantId(), () -> {
            aliasService.resolve(principal.tenantId(), alias);
            return new ModelEntry(alias, OffsetDateTime.now().toEpochSecond(), OWNER);
        });
    }

    /**
     * 非流式对话。
     *
     * @param rawKey    明文 API Key
     * @param command   对话命令
     * @param sessionId 可选会话 ID
     * @return 运行时响应（OpenAI 格式）
     */
    public JsonNode chat(String rawKey, OpenAiChatCommand command, String sessionId) {
        InferenceApiKeyService.Principal principal = apiKeyService.authenticate(rawKey);
        return withTenant(principal.tenantId(), () -> {
            ResolvedContext context = resolveContext(principal, command, sessionId);
            JsonNode result = chatService.chatConsole(context.request());
            normalizeModel(result, context.alias());
            log.info("[OPENAI] chat key={} tenant={} model={} target={}:{} stream=false status=ok",
                    InferenceApiKeyService.logId(principal), principal.tenantId(), context.alias(),
                    context.resolved().targetType(), context.resolved().targetId());
            return result;
        });
    }

    /**
     * 流式对话。
     *
     * @param rawKey    明文 API Key
     * @param command   对话命令
     * @param sessionId 可选会话 ID
     * @return SseEmitter
     */
    public SseEmitter stream(String rawKey, OpenAiChatCommand command, String sessionId) {
        InferenceApiKeyService.Principal principal = apiKeyService.authenticate(rawKey);
        return withTenant(principal.tenantId(), () -> {
            ResolvedContext context = resolveContext(principal, command, sessionId);
            SseEmitter emitter = chatService.streamConsole(context.request(), null);
            log.info("[OPENAI] chat key={} tenant={} model={} target={}:{} stream=true status=accepted",
                    InferenceApiKeyService.logId(principal), principal.tenantId(), context.alias(),
                    context.resolved().targetType(), context.resolved().targetId());
            return emitter;
        });
    }

    private ResolvedContext resolveContext(InferenceApiKeyService.Principal principal,
                                           OpenAiChatCommand command, String sessionId) {
        String alias = InferenceOpenAiSupport.normalizeAlias(command.model());
        apiKeyService.requireAllowed(principal, alias);
        validateMessages(command.messages());
        validateMaxTokens(command.maxTokens());
        InferenceModelAliasService.Resolved resolved = aliasService.resolve(principal.tenantId(), alias);
        InferenceChatRequest request = toRequest(command, resolved, alias, sessionId);
        return new ResolvedContext(alias, resolved, request);
    }

    private InferenceChatRequest toRequest(OpenAiChatCommand command,
                                           InferenceModelAliasService.Resolved resolved,
                                           String alias, String sessionId) {
        boolean endpoint = resolved.endpoint();
        String effectiveSession = endpoint ? sessionId : routeSession(sessionId, command.user());
        return new InferenceChatRequest(endpoint ? resolved.targetId() : null,
                endpoint ? null : resolved.targetId(), effectiveSession, alias,
                command.messages(), null, command.maxTokens(), command.temperature(),
                command.topP(), command.seed(), Boolean.TRUE.equals(command.stream()));
    }

    private static String routeSession(String sessionId, String user) {
        if (sessionId != null && !sessionId.isBlank()) {
            return sessionId.trim();
        }
        if (user != null && !user.isBlank()) {
            return user.trim();
        }
        return UUID.randomUUID().toString();
    }

    private static void validateMessages(JsonNode messages) {
        if (messages == null || !messages.isArray() || messages.isEmpty()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "messages 必须为非空数组");
        }
    }

    private static void validateMaxTokens(Integer maxTokens) {
        if (maxTokens != null && maxTokens <= 0) {
            throw new BizException(ErrorCode.INVALID_PARAM, "max_tokens 必须大于 0");
        }
    }

    private static void normalizeModel(JsonNode result, String alias) {
        if (result instanceof ObjectNode object) {
            object.put("model", alias);
        }
    }

    private ModelEntry toEntry(InferenceModelAlias alias) {
        long created = alias.getCreatedAt() == null ? OffsetDateTime.now().toEpochSecond()
                : alias.getCreatedAt().toEpochSecond();
        return new ModelEntry(alias.getAlias(), created, OWNER);
    }

    private <T> T withTenant(long tenantId, Supplier<T> action) {
        long previous = TenantContext.getTenantId();
        TenantContext.set(tenantId);
        try {
            return action.get();
        } finally {
            TenantContext.set(previous);
        }
    }

    /** 可见模型条目。 */
    public record ModelEntry(String id, long created, String ownedBy) {
    }

    private record ResolvedContext(String alias, InferenceModelAliasService.Resolved resolved,
                                   InferenceChatRequest request) {
    }
}
