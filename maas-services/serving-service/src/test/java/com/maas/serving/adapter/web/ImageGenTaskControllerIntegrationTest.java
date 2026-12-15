/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.serving.app.service.ImageGenTaskService;
import com.maas.serving.domain.entity.ImageGenTask;
import com.maas.serving.domain.vo.ImageGenStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 图像生成任务 Controller / SKIP LOCKED 集成测试。
 *
 * <p>分层：adapter/web。真实 PostgreSQL（Testcontainers）。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Transactional
@Testcontainers
class ImageGenTaskControllerIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_imagegen_task")
            .withUsername("maas")
            .withPassword("maas");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", ImageGenTaskControllerIntegrationTest::jdbcUrl);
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
    private ImageGenTaskService taskService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void createIsIdempotentAndQueryable() throws Exception {
        String key = "it-" + UUID.randomUUID();
        long id = create(key);
        long again = create(key);
        assertEquals(id, again);

        mockMvc.perform(get("/api/v1/imagegen/tasks/{id}", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("queued"))
                .andExpect(jsonPath("$.data.modelId").value("sdxl"))
                .andExpect(jsonPath("$.data.prompt").value("a cat"));
    }

    @Test
    void listTasksReturnsTenantPage() throws Exception {
        create("list-" + UUID.randomUUID());
        mockMvc.perform(get("/api/v1/imagegen/tasks")
                        .header("X-Tenant-Id", TENANT)
                        .param("page", "1")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").isNumber())
                .andExpect(jsonPath("$.data.records").isArray())
                .andExpect(jsonPath("$.data.records[0].promptSummary").value("a cat"));
    }

    @Test
    void createPersistsSnapshotMaxCount() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/imagegen/generations")
                        .header("X-Tenant-Id", TENANT)
                        .header("Idempotency-Key", "max-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelId", "sdxl",
                                "baseModelUri", "s3://maas-models/base/sdxl/",
                                "baseDigest", "sdxl-base-1.0",
                                "prompt", "a cat",
                                "width", 512,
                                "height", 512,
                                "steps", 30,
                                "snapshotEnabled", true,
                                "snapshotIntervalSteps", 2,
                                "snapshotMaxCount", 20))))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.snapshotMaxCount").value(20))
                .andReturn();
        assertNotNull(result.getResponse().getContentAsString());
    }

    @Test
    void lifecycleScopeHidesOldTerminalTasks() throws Exception {
        long oldId = create("scope-old-" + UUID.randomUUID());
        mockMvc.perform(post("/api/v1/imagegen/tasks/{id}/cancel", oldId)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk());
        jdbcTemplate.update("""
                UPDATE imagegen_task
                SET finished_at = now() - interval '8 days',
                    updated_at = now() - interval '8 days'
                WHERE id = ?
                """, oldId);
        long activeId = create("scope-active-" + UUID.randomUUID());

        mockMvc.perform(get("/api/v1/imagegen/tasks")
                        .header("X-Tenant-Id", TENANT)
                        .param("page", "1")
                        .param("size", "100")
                        .param("scope", "active"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].id").value(String.valueOf(activeId)));

        mockMvc.perform(get("/api/v1/imagegen/tasks")
                        .header("X-Tenant-Id", TENANT)
                        .param("page", "1")
                        .param("size", "100")
                        .param("scope", "recent"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].id").value(String.valueOf(activeId)));

        mockMvc.perform(get("/api/v1/imagegen/tasks")
                        .header("X-Tenant-Id", TENANT)
                        .param("page", "1")
                        .param("size", "100")
                        .param("scope", "all"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2));
    }

    @Test
    void progressAndSnapshotAreExposed() throws Exception {
        long id = create("progress-" + UUID.randomUUID());
        ImageGenTask task = taskService.leaseNext("worker-progress").orElseThrow();
        long taskId = task.getId();
        taskService.applyProgress(taskId, "worker-progress", "loading", 20, null, 10, null);
        taskService.applyProgress(taskId, "worker-progress", "running", 58, 6, 10, 12);
        taskService.recordSnapshot(taskId, "worker-progress", 6, 10,
                "maas-models", "images/1/" + taskId + "/snapshots/step-0006.png",
                "sha256:snapshot", 123L);
        taskService.recordSnapshot(taskId, "worker-progress", 6, 10,
                "maas-models", "images/1/" + taskId + "/snapshots/step-0006.png",
                "sha256:snapshot", 123L);

        mockMvc.perform(get("/api/v1/imagegen/tasks/{id}", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.progress").value(58))
                .andExpect(jsonPath("$.data.currentStep").value(6))
                .andExpect(jsonPath("$.data.totalSteps").value(10))
                .andExpect(jsonPath("$.data.snapshotCount").value(1))
                .andExpect(jsonPath("$.data.latestSnapshotStep").value(6));

        mockMvc.perform(get("/api/v1/imagegen/tasks/{id}/snapshots", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].step").value(6))
                .andExpect(jsonPath("$.data[0].totalSteps").value(10));
    }

    @Test
    void deleteCancelledTaskCleansSnapshots() throws Exception {
        long id = create("delete-" + UUID.randomUUID());
        ImageGenTask task = taskService.leaseNext("worker-delete").orElseThrow();
        taskService.recordSnapshot(task.getId(), "worker-delete", 3, 8,
                "maas-models", "images/1/" + task.getId() + "/snapshots/step-0003.png",
                "sha256:snapshot", 10L);
        mockMvc.perform(post("/api/v1/imagegen/tasks/{id}/cancel", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("leased"))
                .andExpect(jsonPath("$.data.cancelRequestedAt").exists());
        taskService.confirmCancel(id, "worker-delete");

        mockMvc.perform(delete("/api/v1/imagegen/tasks/{id}", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/imagegen/tasks/{id}", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isNotFound());
    }

    @Test
    void queueLeaseUsesSkipLocked() throws Exception {
        long first = create("lease-a-" + UUID.randomUUID());
        long second = create("lease-b-" + UUID.randomUUID());

        ImageGenTask leased = taskService.leaseNext("worker-it").orElseThrow();
        assertEquals(ImageGenStatus.LEASED, leased.getStatus());
        assertEquals(first, leased.getId());

        ImageGenTask next = taskService.leaseNext("worker-it-2").orElseThrow();
        assertEquals(second, next.getId());
        assertEquals(ImageGenStatus.LEASED, next.getStatus());
    }

    @Test
    void cancelQueuedTask() throws Exception {
        long id = create("cancel-" + UUID.randomUUID());
        mockMvc.perform(post("/api/v1/imagegen/tasks/{id}/cancel", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("cancelled"));
    }

    private long create(String idempotencyKey) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/imagegen/generations")
                        .header("X-Tenant-Id", TENANT)
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelId", "sdxl",
                                "baseModelUri", "s3://maas-models/base/sdxl/",
                                "baseDigest", "sdxl-base-1.0",
                                "prompt", "a cat",
                                "width", 1024,
                                "height", 1024,
                                "steps", 30))))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
        assertNotNull(data.get("id"));
        return data.path("id").asLong();
    }
}
