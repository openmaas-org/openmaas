/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler;

import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.scheduler.adapter.web.dto.GpuResponses;
import com.maas.scheduler.app.port.RuntimeReleaseClient;
import com.maas.scheduler.app.service.GpuIngestService;
import com.maas.scheduler.app.service.GpuPolicyService;
import com.maas.scheduler.app.service.GpuQueryService;
import com.maas.scheduler.app.service.GpuReleaseService;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * GPU 手动释放测试（M2-④）：成功/幂等/未确认/不存在。
 */
@Testcontainers
class GpuReleaseTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas").withUsername("maas").withPassword("maas");

    static JdbcTemplate jdbc;
    static GpuIngestService ingest;
    static GpuQueryService query;
    static GpuReleaseService releaseService;
    static boolean clientOk = true;

    @BeforeAll
    static void setup() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("gpu").defaultSchema("gpu").createSchemas(true)
                .locations("classpath:db/migration").load().migrate();
        DriverManagerDataSource ds = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl() + "?currentSchema=gpu",
                POSTGRES.getUsername(), POSTGRES.getPassword());
        jdbc = new JdbcTemplate(ds);
        GpuPolicyService policy = new GpuPolicyService(jdbc);
        ingest = new GpuIngestService(jdbc, policy);
        query = new GpuQueryService(jdbc);
        RuntimeReleaseClient fake = (runtimeType, taskId) -> clientOk;
        releaseService = new GpuReleaseService(jdbc, policy, fake, query);
        TenantContext.set(0L);
    }

    private long seedRunning(String nodeId, String taskId) {
        ingest.onRegister(nodeId, new WsPayloads.GpuRegister(nodeId, null, "7.2",
                List.of(new WsPayloads.GpuDeviceInfo(0, "amd", "gfx1151", 68719476736L, null))));
        ingest.onNodeStatus(nodeId, "model-inference-worker", List.of(
                new WsPayloads.GpuTaskUsage(taskId, "model-inference-worker", 0, 100L,
                        java.time.OffsetDateTime.now().toString())));
        return query.allocations("model-inference-worker", "running", 1, 50).records().get(0).id();
    }

    @Test
    void releaseSuccessThenIdempotent() {
        clientOk = true;
        long id = seedRunning("n-rel", "rel-1");
        GpuResponses.AllocationView released = releaseService.release(id);
        assertEquals("released", released.status());
        assertEquals("manual", released.reason());
        long events = query.events("manual_release", "n-rel", 1, 50).total();
        assertTrue(events >= 1);
        // 幂等：再次释放不产生新事件
        assertEquals("released", releaseService.release(id).status());
        assertEquals(events, query.events("manual_release", "n-rel", 1, 50).total());
        // 设备无运行分配 → unloaded
        String state = jdbc.queryForObject(
                "SELECT state FROM gpu.gpu_device WHERE node_id='n-rel' AND device_index=0", String.class);
        assertEquals("unloaded", state);
    }

    @Test
    void releaseUnconfirmed() {
        clientOk = false;
        long id = seedRunning("n-rel2", "rel-2");
        GpuResponses.AllocationView released = releaseService.release(id);
        assertEquals("released", released.status());
        assertEquals("manual-unconfirmed", released.reason());
        clientOk = true;
    }

    @Test
    void resumedAfterRelease() {
        clientOk = true;
        long id = seedRunning("n-resume", "res-1");
        releaseService.release(id);
        assertEquals("released", query.allocation(id).status());
        // 任务重新上报（cold 唤醒）→ 复活为 running，清除原因
        ingest.onNodeStatus("n-resume", "model-inference-worker", List.of(
                new WsPayloads.GpuTaskUsage("res-1", "model-inference-worker", 0, 100L,
                        java.time.OffsetDateTime.now().toString())));
        GpuResponses.AllocationView resumed = query.allocation(id);
        assertEquals("running", resumed.status());
        assertEquals(null, resumed.reason());
        assertTrue(query.events("alloc", "n-resume", 1, 50).records().stream()
                .anyMatch(e -> "resumed".equals(e.reason())));
    }

    @Test
    void releaseNotFound() {
        assertThrows(BizException.class, () -> releaseService.release(999999999L));
    }
}
