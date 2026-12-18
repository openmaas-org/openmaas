package com.maas.serving.adapter.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.serving.app.service.InferenceChatService;
import com.maas.serving.adapter.web.dto.InferenceChatRequest;
import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.domain.vo.Engine;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 独立 OpenAI 兼容入口集成测试。
 *
 * <p>真实 PostgreSQL（Testcontainers）；推理转发服务用 mock，验证认证/别名/协议转换。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Transactional
@Testcontainers
class OpenAiCompatibleControllerIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_serving")
            .withUsername("maas")
            .withPassword("maas");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", OpenAiCompatibleControllerIntegrationTest::jdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    private static String jdbcUrl() {
        String url = POSTGRES.getJdbcUrl();
        return url.contains("?")
                ? url + "&stringtype=unspecified&currentSchema=serving"
                : url + "?stringtype=unspecified&currentSchema=serving";
    }

    private static final String TENANT = "0";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private InferenceInstanceRepository instanceRepository;

    @MockBean
    private InferenceChatService chatService;

    @Test
    @DisplayName("model alias + 租户 Key 调用 chat/completions 并返回 OpenAI 响应")
    void chatWithAliasAndTenantKey() throws Exception {
        long endpointId = createRunningEndpoint();
        String alias = "demo-" + UUID.randomUUID();
        createAlias(alias, endpointId);
        String apiKey = createKey(List.of(alias), null);
        ObjectNode upstream = objectMapper.createObjectNode()
                .put("id", "chatcmpl-1").put("object", "chat.completion").put("model", "upstream");
        upstream.putArray("choices").addObject().put("finish_reason", "stop");
        when(chatService.chatConsole(any())).thenReturn(upstream);

        mockMvc.perform(post("/v1/chat/completions")
                        .header("Authorization", "Bearer " + apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "model", alias,
                                "messages", List.of(Map.of("role", "user", "content", "hi")),
                                "max_tokens", 32))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.object").value("chat.completion"))
                .andExpect(jsonPath("$.model").value(alias))
                .andExpect(jsonPath("$.choices[0].finish_reason").value("stop"));

        ArgumentCaptor<InferenceChatRequest> captor = ArgumentCaptor.forClass(InferenceChatRequest.class);
        verify(chatService).chatConsole(captor.capture());
        assertEquals(endpointId, captor.getValue().endpointId());
        assertEquals(alias, captor.getValue().model());
        assertEquals(32, captor.getValue().maxTokens());
    }

    @Test
    @DisplayName("模型列表只暴露 Key 可见别名")
    void listModelsUsesKeyScope() throws Exception {
        long endpointId = createRunningEndpoint();
        String alias = "visible-" + UUID.randomUUID();
        String other = "hidden-" + UUID.randomUUID();
        createAlias(alias, endpointId);
        createAlias(other, endpointId);
        String apiKey = createKey(List.of(alias), null);

        mockMvc.perform(get("/v1/models").header("Authorization", "Bearer " + apiKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.object").value("list"))
                .andExpect(jsonPath("$.data[0].id").value(alias))
                .andExpect(jsonPath("$.data[0].owned_by").value("maas"))
                .andExpect(jsonPath("$.data.length()").value(1));
    }

    @Test
    @DisplayName("无效 Key / 未知模型 / 超出范围模型返回 OpenAI 错误")
    void errorsUseOpenAiFormat() throws Exception {
        long endpointId = createRunningEndpoint();
        String alias = "error-" + UUID.randomUUID();
        createAlias(alias, endpointId);
        String scopedKey = createKey(List.of("other-model"), null);

        mockMvc.perform(post("/v1/chat/completions")
                        .header("Authorization", "Bearer invalid")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(chatBody(alias)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("invalid_api_key"));

        mockMvc.perform(post("/v1/chat/completions")
                        .header("Authorization", "Bearer " + scopedKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(chatBody(alias)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("model_not_allowed"));

        String allKey = createKey(null, null);
        mockMvc.perform(post("/v1/chat/completions")
                        .header("Authorization", "Bearer " + allKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(chatBody("missing-model")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("model_not_found"));
    }

    @Test
    @DisplayName("查询单个模型支持别名")
    void getSingleModel() throws Exception {
        long endpointId = createRunningEndpoint();
        String alias = "org/single-" + UUID.randomUUID();
        createAlias(alias, endpointId);
        String apiKey = createKey(List.of(alias), null);

        mockMvc.perform(get("/v1/models/{model}", alias)
                        .header("Authorization", "Bearer " + apiKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(alias))
                .andExpect(jsonPath("$.object").value("model"));
    }

    private long createRunningEndpoint() {
        InferenceInstance instance = new InferenceInstance();
        instance.setName("ep-" + UUID.randomUUID());
        instance.setBaseModelId(1L);
        instance.setEngine(Engine.VLLM);
        instance.setPrecision("bf16");
        instance.setDevice("dry-run");
        instance.setMaxLoras(1);
        instance.setMaxLoraRank(16);
        instance.setDeploymentType("process");
        instance.setOpenaiCompatible(true);
        instance.setAuthMode("api_key");
        instance.setReplicas(1);
        instance.setStatus(com.maas.serving.domain.vo.InstanceStatus.RUNNING);
        instance.setEndpointUrl("http://localhost:1");
        return instanceRepository.save(instance).getId();
    }

    private void createAlias(String alias, long endpointId) throws Exception {
        mockMvc.perform(post("/api/v1/inference-model-aliases")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "alias", alias, "targetType", "endpoint",
                                "targetId", endpointId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    private String createKey(List<String> allowedModels, String expiresAt) throws Exception {
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("name", "it-" + UUID.randomUUID());
        if (allowedModels != null) {
            body.put("allowedModels", allowedModels);
        }
        if (expiresAt != null) {
            body.put("expiresAt", expiresAt);
        }
        MvcResult result = mockMvc.perform(post("/api/v1/inference-api-keys")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("apiKeyOnce").asText();
    }

    private String chatBody(String model) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "model", model,
                "messages", List.of(Map.of("role", "user", "content", "hi"))));
    }
}
