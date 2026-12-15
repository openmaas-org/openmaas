package com.maas.basemodel.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 基模管理与拉取的 Controller 集成测试。
 *
 * <p>分层：adapter/web。使用真实 PostgreSQL（Testcontainers）+ Flyway 迁移，经 MockMvc 走完整链路；
 * 每个业务功能 1 Happy + 1 Bad。事务回滚保证用例隔离。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Transactional
@Testcontainers
class BaseModelControllerIntegrationTest {

    /** 真实 PostgreSQL 15；与生产同类型以覆盖 JSONB/部分唯一索引等特性。 */
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_base_model")
            .withUsername("maas")
            .withPassword("maas");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", BaseModelControllerIntegrationTest::jdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    /** 追加 stringtype=unspecified 以支持 String 写入 jsonb（Testcontainers URL 可能已带 ? 参数）。 */
    private static String jdbcUrl() {
        String url = POSTGRES.getJdbcUrl();
        return url.contains("?") ? url + "&stringtype=unspecified&currentSchema=base_model" : url + "?stringtype=unspecified&currentSchema=base_model";
    }

    private static final String TENANT = "0";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("注册并查询基模（Happy）")
    void registerAndQuery() throws Exception {
        long id = createModel("it-happy-" + UUID.randomUUID(), "safetensors");
        mockMvc.perform(get("/api/v1/base-models/{id}", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("registered"))
                .andExpect(jsonPath("$.data.tags[0]").value("chat"))
                .andExpect(jsonPath("$.data.sourceRepoId").value("Qwen/Qwen2.5-7B-Instruct"));
    }

    @Test
    @DisplayName("重复注册同名同格式基模（Bad）")
    void duplicateRegister() throws Exception {
        String name = "it-dup-" + UUID.randomUUID();
        createModel(name, "safetensors");
        mockMvc.perform(post("/api/v1/base-models")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(modelBody(name, "safetensors")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40901));
    }

    @Test
    @DisplayName("无在线 puller 触发拉取保持 pending（Happy）")
    void triggerPullStaysPending() throws Exception {
        long id = createModel("it-pull-" + UUID.randomUUID(), "safetensors");
        long taskId = triggerPull(id);
        mockMvc.perform(get("/api/v1/model-pull-tasks/{taskId}", taskId)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("pending"))
                .andExpect(jsonPath("$.data.progress").value(0));
        // 全局任务列表应包含该任务（最新在前）
        mockMvc.perform(get("/api/v1/model-pull-tasks").header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.records[0].taskId").value(String.valueOf(taskId)))
                .andExpect(jsonPath("$.data.records[0].status").value("pending"));
    }

    @Test
    @DisplayName("重复触发拉取复用进行中任务（幂等）")
    void duplicateTriggerReusesActiveTask() throws Exception {
        long id = createModel("it-pull-dup-" + UUID.randomUUID(), "safetensors");
        long firstTaskId = triggerPull(id);
        mockMvc.perform(post("/api/v1/base-models/{id}/pull", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"source\":\"hf\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.taskId").value(String.valueOf(firstTaskId)));
    }

    /** 注册基模并返回 ID。 */
    private long createModel(String name, String weightFormat) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/base-models")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(modelBody(name, weightFormat)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        return read(result).path("data").path("id").asLong();
    }

    /** 触发拉取并返回 taskId。 */
    private long triggerPull(long baseModelId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/base-models/{id}/pull", baseModelId)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"source\":\"hf\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        return read(result).path("data").path("taskId").asLong();
    }

    /** 构造注册请求体。 */
    private String modelBody(String name, String weightFormat) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "name", name,
                "weightFormat", weightFormat,
                "source", "hf",
                "sourceRepoId", "Qwen/Qwen2.5-7B-Instruct",
                "sourceRevision", "main",
                "tags", List.of("chat")));
    }

    /** 解析响应 JSON。 */
    private JsonNode read(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
