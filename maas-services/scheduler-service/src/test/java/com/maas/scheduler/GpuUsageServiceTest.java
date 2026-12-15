/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler;

import com.maas.common.core.tenant.TenantContext;
import com.maas.scheduler.adapter.web.dto.GpuResponses;
import com.maas.scheduler.app.service.GpuQueryService;
import com.maas.scheduler.app.service.GpuUsageService;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * GPU 租约/实际/未纳管统计测试。
 *
 * <p>分层：test。真实 PostgreSQL + 容器快照，验证 leased/actual/unmanaged 与进程归因。</p>
 */
@Testcontainers
class GpuUsageServiceTest {

    private static final long MIB = 1024L * 1024L;

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas").withUsername("maas").withPassword("maas");

    private JdbcTemplate jdbc;
    private GpuUsageService service;

    /** 初始化 schema 与统计服务。 */
    @BeforeEach
    void setUp() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("gpu").defaultSchema("gpu").createSchemas(true)
                .locations("classpath:db/migration").load().migrate();
        DriverManagerDataSource ds = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl() + "&currentSchema=gpu",
                POSTGRES.getUsername(), POSTGRES.getPassword());
        jdbc = new JdbcTemplate(ds);
        jdbc.update("TRUNCATE gpu_device, gpu_lease, gpu_event RESTART IDENTITY CASCADE");
        TenantContext.set(0L);
        service = new GpuUsageService(jdbc, new GpuQueryService(jdbc));
    }

    @Test
    void reportsLeasedActualAndUnmanaged() {
        insertDevice();
        insertLease();

        GpuResponses.UsageView usage = service.usage();

        assertEquals(8_000L * MIB, usage.actualUsedBytes());
        assertEquals(6_000L * MIB, usage.leasedBytes());
        assertEquals(976L * MIB, usage.unmanagedBytes());
        assertEquals(1, usage.devices().size());
        assertEquals(1, usage.devices().get(0).activeLeaseCount());
        assertEquals(2, usage.unmanaged().size());
        assertTrue(usage.unmanaged().stream().anyMatch(item -> "KNOWN_RESIDENT".equals(item.reason())));
        assertTrue(usage.unmanaged().stream().anyMatch(item -> "UNKNOWN_PID".equals(item.reason())));
        assertTrue(usage.unmanaged().stream().noneMatch(item -> "managed".equals(item.containerName())));
    }

    @Test
    void deviceAllowanceCoversSystemBaseline() {
        insertDevice();
        service.setAllowance("n1", 0, 8192, "iGPU baseline");

        GpuResponses.UsageView usage = service.usage();

        assertEquals(0, usage.unmanagedBytes());
        assertTrue(usage.unmanaged().stream().noneMatch(item -> "NO_CONTAINER".equals(item.reason())));
        assertEquals(8192L * MIB, usage.devices().get(0).allowanceBytes());
    }

    /** 插入一张 used=8000MiB 的卡，含受管/未受管容器和一个裸 PID。 */
    private void insertDevice() {
        jdbc.update("""
                INSERT INTO gpu_device
                  (id, tenant_id, node_id, hostname, ip_address, device_index, vendor, arch,
                   vram_total_bytes, vram_used_bytes, vram_free_bytes, state, last_seen_at,
                   pids, containers_json)
                VALUES (1, 0, 'n1', 'host1', '127.0.0.1', 0, 'amd', 'gfx', ?, ?, ?,
                        'active', now(), ARRAY[100,200,300]::bigint[], ?::jsonb)
                """, 64_000L * MIB, 8_000L * MIB, 56_000L * MIB, """
                [
                  {"name":"managed","taskId":"t1","runtimeType":"model-inference-worker",
                   "pids":[100],"vramUsedBytes":5368709120},
                  {"name":"orphan","taskId":"t2","runtimeType":"imagegen-worker",
                   "pids":[200],"vramUsedBytes":1073741824}
                ]
                """);
    }

    /** 插入 t1 的活跃租约（6000MiB）。 */
    private void insertLease() {
        jdbc.update("""
                INSERT INTO gpu_lease
                  (id, tenant_id, task_id, worker_id, runtime_type, node_id, device_index,
                   required_mb, priority, state, fencing_token, expires_at, heartbeat_at,
                   ttl_seconds, lease_type)
                VALUES (100, 0, 't1', 'w1', 'model-inference-worker', 'n1', 0,
                        6000, 50, 'RESERVED', 'token', now() + interval '5 minute', now(),
                        600, 'TASK')
                """);
    }
}
