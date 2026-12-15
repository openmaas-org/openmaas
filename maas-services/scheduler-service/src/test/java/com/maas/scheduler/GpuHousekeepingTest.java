/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler;

import com.maas.common.core.tenant.TenantContext;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.scheduler.app.service.GpuDeviceHousekeepingJob;
import com.maas.scheduler.app.service.GpuIngestService;
import com.maas.scheduler.app.service.GpuPolicyService;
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

/**
 * GPU 设备自动发现与心跳保活测试（M2）：onReport 自动建卡 + 超时离线。
 */
@Testcontainers
class GpuHousekeepingTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas").withUsername("maas").withPassword("maas");

    static JdbcTemplate jdbc;
    static GpuIngestService ingest;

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
        ingest = new GpuIngestService(jdbc, new GpuPolicyService(jdbc));
        TenantContext.set(0L);
    }

    private static WsPayloads.GpuReport report(int index, long used, long free, String state) {
        return new WsPayloads.GpuReport("auto-host", "10.0.0.1", List.of(
                new WsPayloads.GpuDeviceReport(index, used + free, used, free, 5, 40, 20, state, List.of(), null, null, null, null, null, null, null, null, null, null, null, null)), null);
    }

    @Test
    void onReportAutoCreatesDevice() {
        ingest.onReport("auto-node", report(0, 1024L, 2048L, "active"));
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM gpu.gpu_device WHERE node_id='auto-node' AND device_index=0",
                Integer.class);
        assertEquals(1, count);
        String vendor = jdbc.queryForObject(
                "SELECT vendor FROM gpu.gpu_device WHERE node_id='auto-node' AND device_index=0", String.class);
        assertEquals("unknown", vendor);
        Long total = jdbc.queryForObject(
                "SELECT vram_total_bytes FROM gpu.gpu_device WHERE node_id='auto-node' AND device_index=0",
                Long.class);
        assertEquals(3072L, total);
        // 主机名/IP 随 GPU_REPORT 自动写入
        assertEquals("auto-host", jdbc.queryForObject(
                "SELECT hostname FROM gpu.gpu_device WHERE node_id='auto-node'", String.class));
        assertEquals("10.0.0.1", jdbc.queryForObject(
                "SELECT ip_address FROM gpu.gpu_device WHERE node_id='auto-node'", String.class));
    }

    @Test
    void staleDeviceMarkedOffline() {
        ingest.onReport("stale-node", report(0, 1L, 1L, "active"));
        // 将 last_seen_at 回拨到阈值之外
        jdbc.update("UPDATE gpu.gpu_device SET last_seen_at=now() - interval '10 minutes'"
                + " WHERE node_id='stale-node'");
        GpuDeviceHousekeepingJob job = new GpuDeviceHousekeepingJob(jdbc, 300L);
        int updated = job.markOfflineNow();
        assertNotNull(updated);
        String state = jdbc.queryForObject(
                "SELECT state FROM gpu.gpu_device WHERE node_id='stale-node'", String.class);
        assertEquals("offline", state);
        // 再次执行幂等：不重复计数
        assertEquals(0, job.markOfflineNow());
        // 记录仍存在（永不删除）
        Integer remaining = jdbc.queryForObject(
                "SELECT count(*) FROM gpu.gpu_device WHERE node_id='stale-node'", Integer.class);
        assertEquals(1, remaining);
    }

    @Test
    void freshDeviceNotMarkedOffline() {
        ingest.onReport("fresh-node", report(0, 1L, 1L, "active"));
        GpuDeviceHousekeepingJob job = new GpuDeviceHousekeepingJob(jdbc, 300L);
        job.markOfflineNow();
        String state = jdbc.queryForObject(
                "SELECT state FROM gpu.gpu_device WHERE node_id='fresh-node'", String.class);
        assertEquals("active", state);
    }
}
