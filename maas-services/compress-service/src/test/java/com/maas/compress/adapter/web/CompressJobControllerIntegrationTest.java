package com.maas.compress.adapter.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.minio.MinioTemplate;
import com.maas.compress.app.service.CompressionPlanLogService;
import com.maas.compress.domain.entity.CompressionPlanRun;
import com.maas.compress.domain.entity.CompressionStepRun;
import com.maas.compress.domain.port.CatalogClient;
import com.maas.compress.domain.repository.CompressionPlanRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 压缩任务 Controller 集成测试。
 *
 * <p>分层：adapter/web。真实 PostgreSQL（Testcontainers）+ Flyway；跨服务目录用假实现替代。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Transactional
@Testcontainers
@Import(CompressJobControllerIntegrationTest.FakeCatalogConfig.class)
class CompressJobControllerIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_compress").withUsername("maas").withPassword("maas");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", CompressJobControllerIntegrationTest::jdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    private static String jdbcUrl() {
        String url = POSTGRES.getJdbcUrl();
        return url.contains("?") ? url + "&stringtype=unspecified&currentSchema=compress" : url + "?stringtype=unspecified&currentSchema=compress";
    }

    private static final String TENANT = "0";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CompressionPlanRepository planRepository;

    @Autowired
    private CompressionPlanLogService planLogService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockBean
    private MinioTemplate minioTemplate;

    @BeforeEach
    void ensureCrossSchemas() {
        when(minioTemplate.listObjects(anyString(), anyString())).thenReturn(java.util.List.of());
        jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS base_model");
        jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS artifact");
        jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS admin");
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS base_model.base_model (id BIGINT PRIMARY KEY, name VARCHAR(128))");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS artifact.model_artifact (
                  id BIGINT PRIMARY KEY, name VARCHAR(128), stage VARCHAR(16), source_type VARCHAR(16),
                  size_bytes BIGINT, created_at TIMESTAMPTZ DEFAULT now(), deleted SMALLINT DEFAULT 0,
                  parent_artifact_id BIGINT, storage_uri VARCHAR(512))
                """);
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS admin.sys_user (id BIGINT PRIMARY KEY, username VARCHAR(64), display_name VARCHAR(128))");
    }

    @Test
    @DisplayName("创建并查询压缩任务（Happy）")
    void createAndQuery() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/compress-jobs")
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content(body("cj-" + UUID.randomUUID(), "awq")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("pending"))
                .andExpect(jsonPath("$.data.method").value("awq"))
                .andReturn();
        long id = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        mockMvc.perform(get("/api/v1/compress-jobs/{id}", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.targetQuant").value("int4"))
                .andExpect(jsonPath("$.data.sourceModelId").value("1"));
    }

    @Test
    @DisplayName("执行器租约单持有者")
    void executorLeaseSingleOwner() {
        String ownerA = "replica-a-" + UUID.randomUUID();
        String ownerB = "replica-b-" + UUID.randomUUID();
        assertTrue(planRepository.tryAcquireExecutorLease(ownerA, 30));
        assertFalse(planRepository.tryAcquireExecutorLease(ownerB, 30));
        assertTrue(planRepository.tryAcquireExecutorLease(ownerA, 30));
    }

    @Test
    @DisplayName("模板发布/归档 RBAC")
    void templatePublishRequiresAdminRole() throws Exception {
        mockMvc.perform(post("/api/v1/compression-plan-templates")
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "TENANT_USER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "rbac-" + UUID.randomUUID().toString().substring(0, 8),
                                "name", "RBAC", "steps", java.util.List.of(Map.of("stepKey", "gguf",
                                        "stepType", "TRANSFORM", "subtype", "gguf")),
                                "edges", java.util.List.of()))))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("步骤日志快照与脱敏")
    void stepLogSnapshot() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/compression-plans")
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "log-" + UUID.randomUUID(), "sourceModelId", 1L,
                                "steps", java.util.List.of(Map.of("stepKey", "gguf",
                                        "stepType", "TRANSFORM", "subtype", "gguf"))))))
                .andExpect(status().isOk()).andReturn();
        var data = objectMapper.readTree(created.getResponse().getContentAsString()).path("data");
        long planId = data.path("plan").path("id").asLong();
        long stepId = data.path("steps").get(0).path("id").asLong();
        CompressionPlanRun run = planRepository.saveRun(new CompressionPlanRun(null, 0L, planId,
                "running", null, null, null, null, null, null));
        CompressionStepRun stepRun = planRepository.saveStepRun(new CompressionStepRun(null, 0L,
                run.id(), stepId, "running", 0, 0, null, null, null, null, null, null, null));
        planLogService.append(0L, planId, run.id(), stepRun.id(), 1L, "INFO",
                "token=abc /home/dev/model");
        mockMvc.perform(get("/api/v1/compression-plans/{planId}/step-runs/{stepRunId}/logs",
                        planId, stepRun.id()).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.type").value("snapshot"))
                .andExpect(jsonPath("$.data.data.length()").value(1))
                .andExpect(jsonPath("$.data.data[0].message").value("token=*** [path]"));
    }

    @Test
    @DisplayName("模板提交审核与通过")
    void templateReviewFlow() throws Exception {
        String code = "review-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult created = mockMvc.perform(post("/api/v1/compression-plan-templates")
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "PLATFORM_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", code, "name", "Review", "steps", java.util.List.of(
                                        Map.of("stepKey", "gguf", "stepType", "TRANSFORM",
                                                "subtype", "gguf")), "edges", java.util.List.of()))))
                .andExpect(status().isOk()).andReturn();
        long id = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        mockMvc.perform(post("/api/v1/compression-plan-templates/{id}/submit-review", id)
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "PLATFORM_ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("reviewing"));
        mockMvc.perform(post("/api/v1/compression-plan-templates/{id}/approve", id)
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "PLATFORM_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"ok\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("published"));
    }

    @Test
    @DisplayName("方案布局保存并回读")
    void planLayoutRoundTrip() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/compression-plans")
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "canvas-layout-" + UUID.randomUUID(),
                                "templateId", "canvas", "sourceModelId", 1L,
                                "steps", java.util.List.of(Map.of("stepKey", "gguf",
                                        "stepType", "TRANSFORM", "subtype", "gguf")),
                                "layout", Map.of("positions", Map.of("gguf", Map.of("x", 12, "y", 34)))))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.plan.layout.positions.gguf.x").value(12))
                .andReturn();
        long id = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("plan").path("id").asLong();
        mockMvc.perform(get("/api/v1/compression-plans/{id}", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.plan.layout.positions.gguf.y").value(34));
    }

    @Test
    @DisplayName("方案创建幂等键")
    void planCreateIdempotency() throws Exception {
        String key = "idem-" + UUID.randomUUID();
        String body = objectMapper.writeValueAsString(Map.of(
                "name", "idem-" + UUID.randomUUID(), "templateId", "quick", "sourceModelId", 1L,
                "steps", java.util.List.of(Map.of("stepKey", "gguf", "stepType", "TRANSFORM",
                        "subtype", "gguf"))));
        MvcResult first = mockMvc.perform(post("/api/v1/compression-plans")
                        .header("X-Tenant-Id", TENANT).header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn();
        long firstId = objectMapper.readTree(first.getResponse().getContentAsString())
                .path("data").path("plan").path("id").asLong();
        MvcResult second = mockMvc.perform(post("/api/v1/compression-plans")
                        .header("X-Tenant-Id", TENANT).header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn();
        long secondId = objectMapper.readTree(second.getResponse().getContentAsString())
                .path("data").path("plan").path("id").asLong();
        assertTrue(firstId == secondId);
    }

    @Test
    @DisplayName("方案归档/恢复与列表范围")
    void planArchiveScope() throws Exception {
        String name = "archive-" + UUID.randomUUID();
        MvcResult created = mockMvc.perform(post("/api/v1/compression-plans")
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", name, "templateId", "quick", "sourceModelId", 1L,
                                "steps", java.util.List.of(Map.of("stepKey", "gguf",
                                        "stepType", "TRANSFORM", "subtype", "gguf"))))))
                .andExpect(status().isOk()).andReturn();
        long id = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("plan").path("id").asLong();
        assertTrue(listContains("default", id));
        mockMvc.perform(post("/api/v1/compression-plans/{id}/archive", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk());
        assertFalse(listContains("default", id));
        assertTrue(listContains("archived", id));
        mockMvc.perform(post("/api/v1/compression-plans/{id}/unarchive", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk());
        assertTrue(listContains("default", id));
    }

    @Test
    @DisplayName("存储治理概览与 dry-run 只读")
    void storageGovernanceReadOnly() throws Exception {
        mockMvc.perform(get("/api/v1/compression-storage/overview")
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "PLATFORM_ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deletionEnabled").value(false));
        mockMvc.perform(get("/api/v1/compression-storage/orphan-prefixes")
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "PLATFORM_ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orphanCount").value(0));
        mockMvc.perform(get("/api/v1/compression-storage/dry-run")
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "PLATFORM_ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deletionEnabled").value(false))
                .andExpect(jsonPath("$.data.note").exists());
    }

    @Test
    @DisplayName("失败 run 前缀清理请求与取消")
    void failedRunPrefixCleanup() throws Exception {
        long jobId = System.currentTimeMillis();
        String name = "cleanup-failed-" + jobId;
        jdbcTemplate.update("""
                INSERT INTO compress.compression_job
                  (id,tenant_id,name,method,status,progress)
                VALUES (?,0,?,'awq','failed',100)
                """, jobId, name);
        String prefix = "compress/tenant-0/" + name + "/";
        when(minioTemplate.listObjects("maas-artifacts", prefix))
                .thenReturn(java.util.List.of(new MinioTemplate.ObjectEntry("x", prefix + "x", 128L)));
        MvcResult result = mockMvc.perform(post("/api/v1/compression-storage/cleanup/failed-run/{jobId}", jobId)
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "PLATFORM_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"test\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("pending"))
                .andReturn();
        long cleanupId = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        mockMvc.perform(post("/api/v1/compression-storage/cleanup/jobs/{id}/cancel", cleanupId)
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "PLATFORM_ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("cancelled"));
    }

    @Test
    @DisplayName("批量清理预览与提交")
    void batchCleanupPreviewSubmit() throws Exception {
        long jobId = System.currentTimeMillis() + 1;
        String name = "batch-cleanup-" + jobId;
        jdbcTemplate.update("""
                INSERT INTO compress.compression_job
                  (id,tenant_id,name,method,status,progress)
                VALUES (?,0,?,'awq','failed',100)
                """, jobId, name);
        String prefix = "compress/tenant-0/" + name + "/";
        when(minioTemplate.listObjects("maas-artifacts", prefix))
                .thenReturn(java.util.List.of(new MinioTemplate.ObjectEntry("x", prefix + "x", 64L)));
        String payload = objectMapper.writeValueAsString(Map.of(
                "candidates", java.util.List.of(Map.of("type", "failed_run_prefix", "sourceId", jobId))));
        mockMvc.perform(post("/api/v1/compression-storage/cleanup/batch-preview")
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "PLATFORM_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ready").value(true))
                .andExpect(jsonPath("$.data.totalBytes").value(64));
        mockMvc.perform(post("/api/v1/compression-storage/cleanup/batch")
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "PLATFORM_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "candidates", java.util.List.of(Map.of("type", "failed_run_prefix", "sourceId", jobId)),
                                "reason", "test batch"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(true))
                .andExpect(jsonPath("$.data.requested.length()").value(1));
    }

    private boolean listContains(String scope, long planId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/compression-plans")
                        .header("X-Tenant-Id", TENANT)
                        .param("scope", scope).param("size", "100"))
                .andExpect(status().isOk()).andReturn();
        for (com.fasterxml.jackson.databind.JsonNode row : objectMapper.readTree(
                result.getResponse().getContentAsString()).path("data").path("records")) {
            if (row.path("id").asLong() == planId) return true;
        }
        return false;
    }

    @Test
    @DisplayName("方案对比可比性")
    void planCompare() throws Exception {
        String bodyA = objectMapper.writeValueAsString(Map.of(
                "name", "cmp-a-" + UUID.randomUUID(), "sourceModelId", 1L,
                "steps", java.util.List.of(Map.of("stepKey", "gguf", "stepType", "TRANSFORM",
                        "subtype", "gguf"))));
        String bodyB = objectMapper.writeValueAsString(Map.of(
                "name", "cmp-b-" + UUID.randomUUID(), "sourceModelId", 1L,
                "steps", java.util.List.of(Map.of("stepKey", "gguf", "stepType", "TRANSFORM",
                        "subtype", "gguf"))));
        long a = objectMapper.readTree(mockMvc.perform(post("/api/v1/compression-plans")
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content(bodyA)).andReturn().getResponse().getContentAsString())
                .path("data").path("plan").path("id").asLong();
        long b = objectMapper.readTree(mockMvc.perform(post("/api/v1/compression-plans")
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content(bodyB)).andReturn().getResponse().getContentAsString())
                .path("data").path("plan").path("id").asLong();
        mockMvc.perform(post("/api/v1/compression-plans/compare")
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("planIds", java.util.List.of(a, b)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.comparable").value(false))
                .andExpect(jsonPath("$.data.comparisonKey").exists())
                .andExpect(jsonPath("$.data.plans.length()").value(2));
    }

    @Test
    @DisplayName("方案模板创建/发布/实例化")
    void templateLifecycle() throws Exception {
        mockMvc.perform(get("/api/v1/compression-plan-templates").header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());
        String code = "custom-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult result = mockMvc.perform(post("/api/v1/compression-plan-templates")
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "PLATFORM_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", code, "name", "Custom", "description", "test",
                                "steps", java.util.List.of(Map.of("stepKey", "gguf",
                                        "stepType", "TRANSFORM", "subtype", "gguf")),
                                "edges", java.util.List.of(),
                                "inputSchema", Map.of("source", true)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("draft"))
                .andReturn();
        long id = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        mockMvc.perform(post("/api/v1/compression-plan-templates/{id}/publish", id)
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "PLATFORM_ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("published"));
        mockMvc.perform(get("/api/v1/compression-plan-templates/{id}/versions", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].version").value(1))
                .andExpect(jsonPath("$.data[0].publishedAt").exists());
        mockMvc.perform(post("/api/v1/compression-plan-templates/{id}/rollback/1", id)
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "PLATFORM_ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("draft"))
                .andExpect(jsonPath("$.data.version").value(2));
        mockMvc.perform(get("/api/v1/compression-plan-templates/{id}/versions", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));
        mockMvc.perform(post("/api/v1/compression-plan-templates/{id}/publish", id)
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "PLATFORM_ADMIN"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/compression-plan-templates/{id}/instantiate", id)
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "instantiated-" + code, "sourceModelId", 1L))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.plan.name").value("instantiated-" + code))
                .andExpect(jsonPath("$.data.steps[0].subtype").value("gguf"));
        mockMvc.perform(get("/api/v1/compression-plan-templates/{id}", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.usageCount").value(1));
    }

    @Test
    @DisplayName("GGUF Q4_K_M 压缩任务（Happy）")
    void createGgufJob() throws Exception {
        mockMvc.perform(post("/api/v1/compress-jobs")
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "cj-gguf-" + UUID.randomUUID(),
                                "sourceModelId", 1L, "method", "gguf",
                                "targetQuant", "q4_k_m"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.method").value("gguf"))
                .andExpect(jsonPath("$.data.targetQuant").value("q4_k_m"));
    }

    @Test
    @DisplayName("GGUF 使用非 Q4_K_M（Bad）")
    void invalidGgufQuant() throws Exception {
        mockMvc.perform(post("/api/v1/compress-jobs")
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "cj-gguf-bad-" + UUID.randomUUID(),
                                "sourceModelId", 1L, "method", "gguf",
                                "targetQuant", "int4"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GPTQ 缺少校准集（Bad）")
    void gptqRequiresCalibration() throws Exception {
        mockMvc.perform(post("/api/v1/compress-jobs")
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "cj-gptq-nocal-" + UUID.randomUUID(),
                                "sourceModelId", 1L, "method", "gptq", "targetQuant", "int4"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("剪枝缺少校准集（Bad）")
    void pruneRequiresCalibration() throws Exception {
        mockMvc.perform(post("/api/v1/compress-jobs")
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "cj-prune-nocal-" + UUID.randomUUID(),
                                "sourceModelId", 1L, "method", "prune"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("非法压缩方法（Bad）")
    void invalidMethod() throws Exception {
        mockMvc.perform(post("/api/v1/compress-jobs")
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content(body("cj-bad-" + UUID.randomUUID(), "bogus")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000));
    }

    /** 构造创建请求体（源基模方式）。 */
    private String body(String name, String method) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "name", name, "sourceModelId", 1L, "method", method, "targetQuant", "int4",
                "calibrationDatasetId", 2L));
    }

    /** 假目录客户端：基模/制品/数据集均可用。 */
    @TestConfiguration
    static class FakeCatalogConfig {
        @Bean
        @Primary
        CatalogClient fakeCatalogClient() {
            return new CatalogClient() {
                @Override
                public CatalogItem requireBaseModel(Long id) {
                    return new CatalogItem("base_model", id, "qwen", "available",
                            "s3://maas-models/base-models/tenant-0/1/main/", null);
                }

                @Override
                public CatalogItem requireArtifact(Long id) {
                    return new CatalogItem("artifact", id, "adapter", "registered",
                            "s3://maas-artifacts/training/tenant-0/1/", 1L);
                }

                @Override
                public CatalogItem requireDataset(Long id) {
                    return new CatalogItem("dataset", id, "calib", "available",
                            "s3://maas-datasets/datasets/tenant-0/2/v1/data.jsonl", null);
                }
            };
        }
    }
}
