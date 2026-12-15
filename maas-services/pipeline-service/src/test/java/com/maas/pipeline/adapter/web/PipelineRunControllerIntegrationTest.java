/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.pipeline.app.executor.PipelineLeaseService;
import com.maas.pipeline.app.port.PipelineResourceClient;
import com.maas.pipeline.domain.entity.PipelineRun;
import com.maas.pipeline.domain.repository.PipelineRunRepository;
import com.maas.pipeline.domain.vo.PipelinePathType;
import com.maas.pipeline.domain.vo.PipelineRunStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 流水线运行 API 集成测试。
 *
 * <p>分层：adapter/web。真实 PostgreSQL + Flyway，不依赖外部资源服务。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "maas.pipeline.executor.enabled=false")
@AutoConfigureMockMvc
@Transactional
@Testcontainers
class PipelineRunControllerIntegrationTest {

    /** 测试数据库。 */
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_pipeline").withUsername("maas").withPassword("maas");

    /** 测试租户。 */
    private static final String TENANT = "0";

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", PipelineRunControllerIntegrationTest::jdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("maas.minio.access-key", () -> "test");
        registry.add("maas.minio.secret-key", () -> "testtest");
    }

    private static String jdbcUrl() {
        String url = POSTGRES.getJdbcUrl();
        return url.contains("?")
                ? url + "&stringtype=unspecified&currentSchema=pipeline"
                : url + "?stringtype=unspecified&currentSchema=pipeline";
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PipelineRunRepository runRepository;

    @Autowired
    private PipelineLeaseService leaseService;

    @MockBean
    private PipelineResourceClient resourceClient;

    @Test
    @DisplayName("创建草稿、查询、改名、取消")
    void createQueryUpdateCancel() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/pipeline/runs")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pathType":"TRAIN_DEPLOY","baseModelId":1,"datasetId":2}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.stages.length()").value(5))
                .andReturn();
        String runId = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("runId").asText();

        mockMvc.perform(get("/api/v1/pipeline/runs/{runId}", runId).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stages[0].stageKey").value("BASE_MODEL"));

        mockMvc.perform(patch("/api/v1/pipeline/runs/{runId}", runId)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"renamed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("renamed"));

        mockMvc.perform(post("/api/v1/pipeline/runs/{runId}/cancel", runId)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));
    }

    @Test
    @DisplayName("未预检不能启动")
    void startWithoutPreflightFails() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/pipeline/runs")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pathType":"DEPLOY_BASE","baseModelId":1}
                                """))
                .andExpect(status().isOk())
                .andReturn();
        String runId = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("runId").asText();
        mockMvc.perform(post("/api/v1/pipeline/runs/{runId}/start", runId)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"preflightSnapshotId\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000));
    }

    @Test
    @DisplayName("预检通过并生成快照后可启动")
    void preflightAndStart() throws Exception {
        JsonNode base = objectMapper.createObjectNode()
                .put("id", 1).put("status", "available").put("modality", "text")
                .put("licenseType", "apache-2.0").put("licenseCommercialOk", true);
        JsonNode nodes = objectMapper.createArrayNode().add(
                objectMapper.createObjectNode().put("online", true));
        JsonNode caps = objectMapper.createObjectNode().set("engines",
                objectMapper.createArrayNode().add(
                        objectMapper.createObjectNode().put("engine", "vllm").put("enabled", true)));
        when(resourceClient.baseModel(anyLong())).thenReturn(base);
        when(resourceClient.servingRuntimeNodes()).thenReturn(nodes);
        when(resourceClient.inferenceCapabilities()).thenReturn(caps);

        MvcResult created = mockMvc.perform(post("/api/v1/pipeline/runs")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pathType":"DEPLOY_BASE","baseModelId":1}
                                """))
                .andExpect(status().isOk())
                .andReturn();
        String runId = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("runId").asText();

        MvcResult preflight = mockMvc.perform(post("/api/v1/pipeline/runs/{runId}/preflight", runId)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PASS"))
                .andReturn();
        long snapshotId = objectMapper.readTree(preflight.getResponse().getContentAsString())
                .path("data").path("snapshotId").asLong();

        mockMvc.perform(post("/api/v1/pipeline/runs/{runId}/start", runId)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"preflightSnapshotId\":" + snapshotId + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("QUEUED"));
    }

    @Test
    @DisplayName("租约并发领取与过期接管")
    void leaseClaimAndReclaim() {
        PipelineRun run = new PipelineRun();
        run.setTenantId(0L);
        run.setRunId("lease-" + UUID.randomUUID());
        run.setName("lease-test");
        run.setPathType(PipelinePathType.DEPLOY_BASE);
        run.setStatus(PipelineRunStatus.QUEUED);
        run.setBaseModelId(1L);
        run.setRetryCount(0);
        run.setMaxRetry(3);
        run.setLeaseAttempt(0);
        run.setMaxLeaseAttempts(10);
        run.setPriority(0);
        run.setAvailableAt(OffsetDateTime.now().minusSeconds(1));
        PipelineRun saved = runRepository.save(run);

        PipelineRun first = leaseService.claim().orElseThrow();
        org.junit.jupiter.api.Assertions.assertEquals(saved.getRunId(), first.getRunId());
        org.junit.jupiter.api.Assertions.assertTrue(leaseService.claim().isEmpty());

        first.setLeaseUntil(OffsetDateTime.now().minusSeconds(5));
        runRepository.update(first);
        PipelineRun reclaimed = leaseService.claim().orElseThrow();
        org.junit.jupiter.api.Assertions.assertEquals(saved.getRunId(), reclaimed.getRunId());
    }

    @Test
    @DisplayName("pipeline 权限校验")
    void permissionGuard() throws Exception {
        mockMvc.perform(post("/api/v1/pipeline/runs")
                        .header("X-Tenant-Id", TENANT)
                        .header("X-Permission-Enabled", "true")
                        .header("X-User-Role", "TRAINER")
                        .header("X-User-Permissions", "{\"pipeline\":[\"read\"]}")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pathType":"DEPLOY_BASE","baseModelId":1}
                                """))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/pipeline/runs")
                        .header("X-Tenant-Id", TENANT)
                        .header("X-Permission-Enabled", "true")
                        .header("X-User-Role", "TRAINER")
                        .header("X-User-Permissions", "{\"pipeline\":[\"create\",\"read\"]}")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pathType":"DEPLOY_BASE","baseModelId":1}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"));
    }

    @Test
    @DisplayName("路径必填资源校验")
    void pathRequiredResources() throws Exception {
        mockMvc.perform(post("/api/v1/pipeline/runs")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pathType":"DEPLOY_ARTIFACT"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000));
    }
}
