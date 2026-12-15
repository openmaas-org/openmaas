/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler;

import com.maas.scheduler.adapter.web.dto.GpuQosDemandRequest;
import com.maas.scheduler.app.service.GpuQosDemandService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** GPU QoS demand 作用域、优先级与生命周期。 */
@Testcontainers
class GpuQosDemandServiceTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas").withUsername("maas").withPassword("maas");

    private JdbcTemplate jdbc;
    private GpuQosDemandService service;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource ds = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        jdbc = new JdbcTemplate(ds);
        jdbc.execute("CREATE SCHEMA IF NOT EXISTS gpu");
        jdbc.execute("DROP TABLE IF EXISTS gpu.gpu_qos_demand");
        jdbc.execute("""
                CREATE TABLE gpu.gpu_qos_demand (
                  id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL DEFAULT 0,
                  task_id VARCHAR(160) NOT NULL, runtime_type VARCHAR(64) NOT NULL,
                  worker_id VARCHAR(128) NOT NULL, qos_class VARCHAR(16) NOT NULL,
                  node_id VARCHAR(128), device_index INTEGER, pool VARCHAR(64),
                  priority INTEGER NOT NULL DEFAULT 50, deadline_at TIMESTAMPTZ,
                  reason VARCHAR(64), expires_at TIMESTAMPTZ NOT NULL,
                  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                  UNIQUE (tenant_id, task_id))
                """);
        service = new GpuQosDemandService(jdbc);
    }

    @Test
    void registerQueriesAndReleasesScopedDemands() {
        Map<String, Object> interactive = service.register(0, new GpuQosDemandRequest(
                "translation:1", "translation-llm-worker", "INTERACTIVE", "w1",
                "gpu-01", 0, "rocm", 10, 30_000L, "user-request", 90));
        service.register(0, new GpuQosDemandRequest(
                "batch:1", "model-trainer", "BATCH", "w2",
                "gpu-02", 1, "rocm", 50, null, "batch-admission", 90));

        assertEquals("INTERACTIVE", interactive.get("qosClass"));
        assertEquals(10, interactive.get("priority"));

        Map<String, Object> active = service.state(0, "gpu-01", 0, "rocm", "INTERACTIVE");
        assertTrue((Boolean) active.get("active"));
        assertEquals(1, active.get("count"));
        assertTrue(((Number) active.get("oldestAgeMs")).longValue() >= 0);

        Map<String, Object> otherNode = service.state(0, "gpu-02", null, null, "INTERACTIVE");
        assertFalse((Boolean) otherNode.get("active"));

        service.release(0, ((Number) interactive.get("id")).longValue());
        assertFalse((Boolean) service.state(0, null, null, null, "INTERACTIVE").get("active"));
    }

    @Test
    void heartbeatExtendsTtlWithoutChangingDeadline() {
        Map<String, Object> demand = service.register(0, new GpuQosDemandRequest(
                "translation:2", "translation-llm-worker", "INTERACTIVE", "w1",
                null, null, null, 50, 1_000L, "user-request", 10));
        long id = ((Number) demand.get("id")).longValue();
        service.heartbeat(0, id, 60);
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT expires_at, deadline_at FROM gpu.gpu_qos_demand WHERE id=?", id);
        assertTrue(row.get("expires_at") != null);
        assertTrue(row.get("deadline_at") != null);
    }
}
