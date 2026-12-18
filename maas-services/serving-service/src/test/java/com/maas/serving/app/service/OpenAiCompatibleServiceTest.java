package com.maas.serving.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.common.core.tenant.TenantContext;
import com.maas.serving.adapter.web.dto.InferenceChatRequest;
import com.maas.serving.app.dto.OpenAiChatCommand;
import com.maas.serving.domain.entity.InferenceModelAlias;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OpenAiCompatibleServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final InferenceApiKeyService apiKeyService = mock(InferenceApiKeyService.class);
    private final InferenceModelAliasService aliasService = mock(InferenceModelAliasService.class);
    private final InferenceChatService chatService = mock(InferenceChatService.class);
    private final OpenAiCompatibleService service =
            new OpenAiCompatibleService(apiKeyService, aliasService, chatService);
    private final InferenceApiKeyService.Principal principal =
            new InferenceApiKeyService.Principal(5L, 2L, List.of());

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("非流式对话映射别名到端点并回写模型别名")
    void chatMapsAliasToEndpoint() {
        when(apiKeyService.authenticate("raw")).thenReturn(principal);
        when(aliasService.resolve(2L, "demo"))
                .thenReturn(new InferenceModelAliasService.Resolved(
                        "demo", InferenceModelAlias.TARGET_ENDPOINT, 11L));
        ObjectNode upstream = objectMapper.createObjectNode().put("model", "upstream");
        when(chatService.chatConsole(any())).thenReturn(upstream);
        OpenAiChatCommand command = new OpenAiChatCommand("demo",
                messages(),
                false, 128, 0.5, 0.9, 7L, null);

        var result = service.chat("raw", command, null);

        assertEquals("demo", result.path("model").asText());
        ArgumentCaptor<InferenceChatRequest> captor = ArgumentCaptor.forClass(InferenceChatRequest.class);
        verify(chatService).chatConsole(captor.capture());
        assertEquals(11L, captor.getValue().endpointId());
        assertEquals(128, captor.getValue().maxTokens());
        assertEquals(0.9, captor.getValue().topP());
        assertEquals(7L, captor.getValue().seed());
    }

    @Test
    @DisplayName("路由别名使用 user 作为 sticky session")
    void chatMapsAliasToRouteAndSession() {
        when(apiKeyService.authenticate("raw")).thenReturn(principal);
        when(aliasService.resolve(2L, "canary"))
                .thenReturn(new InferenceModelAliasService.Resolved(
                        "canary", InferenceModelAlias.TARGET_ROUTE, 22L));
        when(chatService.chatConsole(any())).thenReturn(objectMapper.createObjectNode());
        OpenAiChatCommand command = new OpenAiChatCommand("canary",
                messages(),
                false, null, null, null, null, "alice");

        service.chat("raw", command, null);

        ArgumentCaptor<InferenceChatRequest> captor = ArgumentCaptor.forClass(InferenceChatRequest.class);
        verify(chatService).chatConsole(captor.capture());
        assertEquals(22L, captor.getValue().routeId());
        assertEquals("alice", captor.getValue().sessionId());
    }

    @Test
    @DisplayName("模型列表按 Key 允许范围过滤")
    void modelsFilterByAllowedScope() {
        InferenceApiKeyService.Principal scoped =
                new InferenceApiKeyService.Principal(5L, 2L, List.of("allowed"));
        when(apiKeyService.authenticate("raw")).thenReturn(scoped);
        InferenceModelAlias allowed = alias("allowed");
        InferenceModelAlias denied = alias("denied");
        when(aliasService.list()).thenReturn(List.of(allowed, denied));

        List<OpenAiCompatibleService.ModelEntry> models = service.models("raw");

        assertEquals(1, models.size());
        assertEquals("allowed", models.get(0).id());
    }

    @Test
    @DisplayName("流式对话委托推理流式服务")
    void streamDelegatesToChatService() {
        when(apiKeyService.authenticate("raw")).thenReturn(principal);
        when(aliasService.resolve(2L, "demo"))
                .thenReturn(new InferenceModelAliasService.Resolved(
                        "demo", InferenceModelAlias.TARGET_ENDPOINT, 11L));
        SseEmitter emitter = new SseEmitter();
        when(chatService.streamConsole(any(), any())).thenReturn(emitter);
        OpenAiChatCommand command = new OpenAiChatCommand("demo",
                messages(),
                true, 16, null, null, null, null);

        SseEmitter result = service.stream("raw", command, null);

        assertTrue(result == emitter);
    }

    private ArrayNode messages() {
        ArrayNode messages = objectMapper.createArrayNode();
        messages.addObject().put("role", "user").put("content", "hi");
        return messages;
    }

    private InferenceModelAlias alias(String name) {
        InferenceModelAlias alias = new InferenceModelAlias();
        alias.setAlias(name);
        alias.setEnabled(true);
        alias.setCreatedAt(OffsetDateTime.now());
        return alias;
    }
}
