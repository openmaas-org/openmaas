package com.maas.serving.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.tenant.TenantContext;
import com.maas.serving.app.service.InferenceCommandService;
import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.port.ArtifactCatalogClient;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.domain.vo.InstanceStatus;
import com.maas.serving.infrastructure.rpc.SchedulerPolicyClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 推理实例 Controller 集成测试。
 *
 * <p>分层：adapter/web。真实 PostgreSQL（Testcontainers）；制品目录用假实现。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Transactional
@Testcontainers
@Import(InferenceControllerIntegrationTest.FakeArtifactConfig.class)
class InferenceControllerIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_serving")
            .withUsername("maas")
            .withPassword("maas");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", InferenceControllerIntegrationTest::jdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    private static String jdbcUrl() {
        String url = POSTGRES.getJdbcUrl();
        return url.contains("?") ? url + "&stringtype=unspecified&currentSchema=serving" : url + "?stringtype=unspecified&currentSchema=serving";
    }

    private static final String TENANT = "0";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private InferenceCommandService commandService;

    @Autowired
    private InferenceInstanceRepository instanceRepository;

    @Test
    @DisplayName("创建并查询推理实例（Happy）")
    void createAndQuery() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/inference-instances")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("it-inf-" + UUID.randomUUID(), 1L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("creating"))
                .andExpect(jsonPath("$.data.engine").value("vllm"))
                .andReturn();
        long id = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        mockMvc.perform(get("/api/v1/inference-instances/{id}", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.artifactId").value("1"));
    }

    @Test
    @DisplayName("能力矩阵开放 vllm/llama-cpp/ollama")
    void capabilities() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/inference-capabilities")
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        JsonNode engines = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("engines");
        java.util.Map<String, Boolean> enabled = new java.util.HashMap<>();
        engines.forEach(item -> enabled.put(item.path("engine").asText(),
                item.path("enabled").asBoolean()));
        assertTrue(enabled.get("vllm"));
        assertTrue(enabled.get("llama-cpp"));
        assertFalse(enabled.get("transformers"));
        assertFalse(enabled.get("tgi"));
        assertTrue(enabled.get("ollama"));
    }

    @Test
    @DisplayName("创建推理端点拒绝未启用引擎（Bad）")
    void createWithDisabledEngine() throws Exception {
        mockMvc.perform(post("/api/v1/inference-endpoints")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "it-inf-transformers-" + UUID.randomUUID(),
                                "baseModelId", 1L, "engine", "transformers"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("创建端点记录版本历史")
    void createEndpointRecordsVersion() throws Exception {
        long id = createEndpoint("it-ver-" + UUID.randomUUID(), 2L);
        mockMvc.perform(get("/api/v1/inference-endpoints/{id}/versions", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data[0].action").value("create"))
                .andExpect(jsonPath("$.data[0].artifactId").value("2"));
    }

    @Test
    @DisplayName("端点请求统计返回窗口快照")
    void endpointStats() throws Exception {
        long id = createEndpoint("it-stats-" + UUID.randomUUID(), 2L);
        mockMvc.perform(get("/api/v1/inference-endpoints/{id}/stats", id)
                        .param("window", "1h")
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.window").value("1h"))
                .andExpect(jsonPath("$.data.requests").value(0));
    }

    @Test
    @DisplayName("端点统计趋势返回分桶")
    void endpointStatsSeries() throws Exception {
        long id = createEndpoint("it-series-" + UUID.randomUUID(), 2L);
        mockMvc.perform(get("/api/v1/inference-endpoints/{id}/stats/series", id)
                        .param("window", "1h")
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.window").value("1h"))
                .andExpect(jsonPath("$.data.bucketSeconds").value(60))
                .andExpect(jsonPath("$.data.points").isArray());
    }

    @Test
    @DisplayName("临时免密开启与恢复")
    void temporaryNoAuth() throws Exception {
        long id = createEndpoint("it-auth-" + UUID.randomUUID(), 2L);
        mockMvc.perform(post("/api/v1/inference-endpoints/{id}/auth/disable", id)
                        .param("minutes", "5")
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.authMode").value("none"))
                .andExpect(jsonPath("$.data.authDisabledUntil").isNotEmpty());
        mockMvc.perform(post("/api/v1/inference-endpoints/{id}/auth/enable", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.authMode").value("api_key"));
    }

    @Test
    @DisplayName("引用不存在的制品（Bad）")
    void createWithMissingArtifact() throws Exception {
        mockMvc.perform(post("/api/v1/inference-instances")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("it-inf-bad-" + UUID.randomUUID(), 9999L)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40400));
    }

    private long createEndpoint(String name, Long artifactId) throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/inference-endpoints")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(name, artifactId)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asLong();
    }

    private String body(String name, Long artifactId) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "name", name, "artifactId", artifactId, "engine", "vllm"));
    }

    /** 假制品目录：任意 ID 可用；9999 抛 NOT_FOUND。 */
    @TestConfiguration
    static class FakeArtifactConfig {
        /** 假 GPU 策略：开启请求自动唤醒，并发上限 1。 */
        @Bean
        @Primary
        SchedulerPolicyClient fakePolicyClient() {
            return new SchedulerPolicyClient("http://localhost:1", new ObjectMapper()) {
                @Override
                public Policy endpointPolicy(String endpointId) {
                    return new Policy(0.0, true, 1);
                }

                @Override
                public Policy runtimePolicy(String runtimeType) {
                    return new Policy(0.0, true, 1);
                }
            };
        }

        @Bean
        @Primary
        ArtifactCatalogClient fakeArtifactCatalogClient() {
            return id -> {
                if (id == 9999L) {
                    throw new com.maas.common.core.exception.BizException(
                            com.maas.common.core.error.ErrorCode.NOT_FOUND, "制品不存在");
                }
                if (id == 2L) {
                    return new ArtifactCatalogClient.ArtifactInfo(id, "merged-art", "available",
                            "merged", "s3://maas-artifacts/training/tenant-0/merged/", "safetensors",
                            1L, null);
                }
                if (id == 3L) {
                    return new ArtifactCatalogClient.ArtifactInfo(id, "gguf-art", "available",
                            "quantized", "s3://maas-artifacts/training/tenant-0/gguf/", "gguf",
                            null, null);
                }
                if (id == 4L) {
                    return new ArtifactCatalogClient.ArtifactInfo(id, "gptq-art", "available",
                            "quantized", "s3://maas-artifacts/compress/tenant-0/gptq/", "safetensors",
                            null, null);
                }
                if (id == 5L) {
                    return new ArtifactCatalogClient.ArtifactInfo(id, "pruned-art", "available",
                            "pruned", "s3://maas-artifacts/compress/tenant-0/pruned/", "safetensors",
                            null, null);
                }
                return new ArtifactCatalogClient.ArtifactInfo(id, "art", "available", "adapter",
                        "s3://maas-artifacts/training/tenant-0/1/", "json", 1L, "lora");
            };
        }
    }

    @Test
    @DisplayName("merged 制品可创建端点（不要求 LoRA）")
    void createMergedEndpoint() throws Exception {
        mockMvc.perform(post("/api/v1/inference-endpoints")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "it-merged-" + UUID.randomUUID(),
                                "artifactId", 2L, "engine", "vllm"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.artifactId").value("2"))
                .andExpect(jsonPath("$.data.loraName").doesNotExist());
    }

    @Test
    @DisplayName("GGUF 制品可创建 llama-cpp 端点")
    void createLlamaCppGgufEndpoint() throws Exception {
        mockMvc.perform(post("/api/v1/inference-endpoints")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "it-gguf-" + UUID.randomUUID(),
                                "artifactId", 3L, "engine", "llama-cpp"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.engine").value("llama-cpp"))
                .andExpect(jsonPath("$.data.artifactId").value("3"));
    }

    @Test
    @DisplayName("量化 safetensors 可创建 vLLM 端点")
    void createQuantizedVllmEndpoint() throws Exception {
        mockMvc.perform(post("/api/v1/inference-endpoints")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "it-gptq-" + UUID.randomUUID(),
                                "artifactId", 4L, "engine", "vllm"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.artifactId").value("4"));
    }

    @Test
    @DisplayName("剪枝 safetensors 可创建 vLLM 端点")
    void createPrunedVllmEndpoint() throws Exception {
        mockMvc.perform(post("/api/v1/inference-endpoints")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "it-pruned-" + UUID.randomUUID(),
                                "artifactId", 5L, "engine", "vllm"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.artifactId").value("5"));
    }

    @Test
    @DisplayName("非 GGUF 制品不能创建 llama-cpp 端点")
    void rejectAdapterForLlamaCpp() throws Exception {
        mockMvc.perform(post("/api/v1/inference-endpoints")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "it-llama-adapter-" + UUID.randomUUID(),
                                "artifactId", 1L, "engine", "llama-cpp"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("释放与唤醒端点（M2）")
    void releaseAndWake() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/inference-endpoints")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("it-inf-wake-" + UUID.randomUUID(), 1L)))
                .andExpect(status().isOk())
                .andReturn();
        long id = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        // 释放（保留记录，置 stopped）
        mockMvc.perform(post("/api/v1/inference-endpoints/{id}/release", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("stopped"));

        // 唤醒（异步 202，置 creating）
        mockMvc.perform(post("/api/v1/inference-endpoints/{id}/wake", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.status").value("creating"));
    }

    @Test
    @DisplayName("空闲卸载后置 cold（M2）")
    void markColdAfterUnload() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/inference-endpoints")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("it-inf-cold-" + UUID.randomUUID(), 1L)))
                .andExpect(status().isOk())
                .andReturn();
        long id = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        TenantContext.set(0L);
        InferenceInstance instance = instanceRepository.findById(id).orElseThrow();
        instance.markRunning("http://inference-worker:8000/v1");
        instanceRepository.update(instance);

        assertTrue(commandService.markColdIfRunning(id, null));
        assertEquals(InstanceStatus.STOPPED, instanceRepository.findById(id).orElseThrow().getStatus());
        // 二次调用幂等
        assertFalse(commandService.markColdIfRunning(id, null));
        TenantContext.clear();
    }

    @Test
    @DisplayName("编辑端点：热更新/不可改/需先停止（M2补充）")
    void updateEndpoint() throws Exception {
        long id = createEndpoint("it-inf-edit-" + UUID.randomUUID(), 1L);
        // 热更新：改名（creating 状态也允许）
        mockMvc.perform(patch("/api/v1/inference-endpoints/{id}", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"renamed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("renamed"));
        // 传入相同 baseModelId → 视为未变更，允许
        mockMvc.perform(patch("/api/v1/inference-endpoints/{id}", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseModelId\":1}"))
                .andExpect(status().isOk());
        // 改 baseModelId → 400
        mockMvc.perform(patch("/api/v1/inference-endpoints/{id}", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseModelId\":2}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000));
        // 未停止时改需重载字段（engine）→ 400
        mockMvc.perform(patch("/api/v1/inference-endpoints/{id}", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"engine\":\"transformers\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000));
        // 停止后可改 configJson 与 engine
        mockMvc.perform(post("/api/v1/inference-endpoints/{id}/stop", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/v1/inference-endpoints/{id}", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"configJson\":\"{\\\"gpu_memory_util\\\":0.2}\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.configJson", org.hamcrest.Matchers.containsString("0.2")));
        mockMvc.perform(patch("/api/v1/inference-endpoints/{id}", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"engine\":\"transformers\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.engine").value("transformers"));
    }

    @Test
    @DisplayName("请求自动唤醒与并发上限（M2）")
    void autoWakeOnRequest() throws Exception {
        long a = createEndpoint("it-inf-auto-a-" + UUID.randomUUID(), 1L);
        String keyA = commandService.rotateApiKey(a);
        mockMvc.perform(post("/api/v1/inference-endpoints/{id}/release", a).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk());
        // 冷端点收到请求 → 自动唤醒（fake 策略 wakeOnRequest=true, max=1）
        mockMvc.perform(post("/api/v1/inference/chat")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", keyA)
                        .content("{\"endpointId\":\"" + a + "\",\"prompt\":\"hi\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", org.hamcrest.Matchers.containsString("已触发自动唤醒")));
        TenantContext.set(0L);
        assertEquals(InstanceStatus.CREATING, instanceRepository.findById(a).orElseThrow().getStatus());

        // 第二个冷端点：并发已达上限
        long b = createEndpoint("it-inf-auto-b-" + UUID.randomUUID(), 1L);
        String keyB = commandService.rotateApiKey(b);
        mockMvc.perform(post("/api/v1/inference-endpoints/{id}/release", b).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/inference/chat")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-API-Key", keyB)
                        .content("{\"endpointId\":\"" + b + "\",\"prompt\":\"hi\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", org.hamcrest.Matchers.containsString("并发唤醒已达上限")));
        TenantContext.clear();
    }

    @Test
    @DisplayName("内部释放接口（M2）")
    void internalRelease() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/inference-endpoints")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("it-inf-intrel-" + UUID.randomUUID(), 1L)))
                .andExpect(status().isOk())
                .andReturn();
        long id = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        mockMvc.perform(post("/internal/inference-endpoints/{id}/release", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }
}
