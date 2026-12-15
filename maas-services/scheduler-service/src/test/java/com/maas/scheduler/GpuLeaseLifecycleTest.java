/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler;

import com.maas.common.core.tenant.TenantContext;
import com.maas.common.gpu.GpuLeaseRequest;
import com.maas.common.gpu.GpuLeaseResponse;
import com.maas.scheduler.adapter.web.dto.GpuResponses;
import com.maas.scheduler.app.service.GpuEventService;
import com.maas.scheduler.app.service.GpuLeaseService;
import com.maas.scheduler.app.service.GpuBreakGlassService;
import com.maas.scheduler.app.service.GpuQueryService;
import com.maas.scheduler.app.service.GpuEventService;
import com.maas.scheduler.infrastructure.rpc.TranslationIdleEvictor;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * GPU 租约释放对账：RELEASING → RELEASED / ORPHANED。
 *
 * <p>分层：test。使用真实 PostgreSQL migration + mock GPU inventory。</p>
 */
@Testcontainers
class GpuLeaseLifecycleTest {

    private static final long MIB = 1024L * 1024L;
    private static final long TENANT = 0L;
    private static final long LEASE_ID = 9001L;
    private static final String TOKEN = "test-token";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas").withUsername("maas").withPassword("maas");

    private JdbcTemplate jdbc;
    private GpuQueryService query;
    private GpuLeaseService service;

    /** 每个用例重置 gpu schema 并构造服务。 */
    @BeforeEach
    void setUp() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("gpu").defaultSchema("gpu").createSchemas(true)
                .cleanDisabled(false).load().clean();
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("gpu").defaultSchema("gpu").createSchemas(true)
                .locations("classpath:db/migration").load().migrate();
        DriverManagerDataSource ds = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl() + "&currentSchema=gpu",
                POSTGRES.getUsername(), POSTGRES.getPassword());
        jdbc = new JdbcTemplate(ds);
        query = mock(GpuQueryService.class);
        service = new GpuLeaseService(jdbc, query, mock(TranslationIdleEvictor.class),
                mock(GpuBreakGlassService.class), new GpuEventService(jdbc),
                new com.maas.scheduler.app.service.GpuTaskContextService(jdbc), false, 0, 50, 30_000, 60_000, 120_000, 120_000, 256, 512, 180_000, new SimpleMeterRegistry());
    }

    @Test
    void releaseConfirmedAfterMemoryDrops() {
        insertLease();
        when(query.nodes()).thenReturn(List.of(node(10_000)), List.of(node(5_000)));

        service.release(LEASE_ID, TOKEN, "model_unloaded", null);
        assertEquals("RELEASING", state());
        assertEquals(1, service.leases(TENANT, "ACTIVE", 10).size());
        service.verifyReleases();
        assertEquals("RELEASED", state());
    }

    @Test
    void runtimeUnloadConfirmsReleaseWithoutMemoryDrop() {
        insertLease();
        when(query.nodes()).thenReturn(List.of(node(10_000)));
        service.release(LEASE_ID, TOKEN, "manual", null);
        assertEquals("RELEASING", state());

        assertTrue(service.confirmRuntimeRelease(TENANT, LEASE_ID, "manual"));
        assertEquals("RELEASED", state());
    }

    @Test
    void runtimeUnloadRecoversOrphanedLease() {
        insertLease();
        when(query.nodes()).thenReturn(List.of(node(10_000)));
        service.release(LEASE_ID, TOKEN, "idle_ttl", null);
        jdbc.update("UPDATE gpu_lease SET release_requested_at=? WHERE id=?",
                OffsetDateTime.now().minusMinutes(3), LEASE_ID);
        service.verifyReleases();
        assertEquals("ORPHANED", state());

        assertTrue(service.confirmRuntimeRelease(TENANT, LEASE_ID, "idle_ttl"));
        assertEquals("RELEASED", state());
    }

    @Test
    void releaseTimesOutToOrphaned() {
        insertLease();
        when(query.nodes()).thenReturn(List.of(node(10_000)), List.of(node(10_000)));
        service.release(LEASE_ID, TOKEN, "model_unloaded", null);
        jdbc.update("UPDATE gpu_lease SET release_requested_at=? WHERE id=?",
                OffsetDateTime.now().minusMinutes(3), LEASE_ID);

        service.verifyReleases();
        assertEquals("ORPHANED", state());
        service.ackOrphan(TENANT, LEASE_ID, "iGPU baseline confirmed");
        assertEquals("RELEASED", state());
    }

    private void insertWorkerBaseLease() {
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO gpu_lease
                  (id, tenant_id, task_id, worker_id, runtime_type, node_id, device_index,
                   required_mb, priority, state, fencing_token, expires_at, heartbeat_at,
                   ttl_seconds, lease_type, created_at, updated_at)
                VALUES (9005, 0, 'worker-base:inference:test', 'model-inference-worker-1',
                        'model-inference-worker', 'n1', 0, 512, 0, 'RESERVED', 'base-token',
                        ?, ?, 900, 'WORKER_BASE', ?, ?)
                """, now.plusMinutes(10), now, now, now);
    }

    /** 插入一条已到期的 QUEUED 租约。 */
    private void insertQueuedLease() {
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO gpu_lease
                  (id, tenant_id, task_id, worker_id, runtime_type, node_id, device_index,
                   required_mb, priority, state, fencing_token, expires_at, heartbeat_at,
                   max_wait_ms, ttl_seconds, lease_type, queued_at, created_at, updated_at)
                VALUES (9004, 0, 'translation:queue-timeout', 'translation-llm-worker',
                        'translation-llm-worker', '', 0, 12288, 30, 'QUEUED', 'queue-token',
                        ?, ?, 300000, 900, 'RESIDENCY', ?, ?, ?)
                """, now.minusSeconds(1), now, now.minusSeconds(301), now, now);
    }

    /** 插入一条 imagegen RESERVED residency 租约。 */
    private void insertImagegenLease() {
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO gpu_lease
                  (id, tenant_id, task_id, worker_id, runtime_type, node_id, device_index,
                   required_mb, priority, state, fencing_token, expires_at, heartbeat_at,
                   ttl_seconds, lease_type, created_at, updated_at)
                VALUES (9003, 0, 'imagegen:imagegen-worker-1:sha256:test',
                        'imagegen-worker-1', 'imagegen-worker', 'n1', 0,
                        38388, 50, 'RESERVED', 'img-token', ?, ?, 900, 'RESIDENCY', ?, ?)
                """, now.plusMinutes(5), now, now, now);
    }

    /** 插入一条 RESERVED residency 租约。 */
    private void insertLease() {
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO gpu_lease
                  (id, tenant_id, task_id, worker_id, runtime_type, node_id, device_index,
                   required_mb, priority, state, fencing_token, expires_at, heartbeat_at,
                   ttl_seconds, lease_type, created_at, updated_at)
                VALUES (?, ?, 'translation:test', 'w1', 'translation-llm-worker', 'n1', 0,
                        4096, 50, 'RESERVED', ?, ?, ?, 900, 'RESIDENCY', ?, ?)
                """, LEASE_ID, TENANT, TOKEN, now.plusMinutes(5), now, now, now);
    }

    /** 构造只含一张卡的 inventory。 */
    private GpuResponses.NodeView node(long usedMb) {
        GpuResponses.DeviceView device = new GpuResponses.DeviceView(
                0, "amd", "gfx", 64_000L * MIB, usedMb * MIB, 0L,
                0, 40, 100, "active", OffsetDateTime.now(), List.of(), List.of());
        return new GpuResponses.NodeView("n1", "node1", "127.0.0.1", List.of(device));
    }

    /** 构造空闲卡 inventory。 */
    private GpuResponses.NodeView freeNode() {
        GpuResponses.DeviceView device = new GpuResponses.DeviceView(
                0, "amd", "gfx", 64_000L * MIB, 0L, 64_000L * MIB,
                0, 40, 100, "active", OffsetDateTime.now(), List.of(), List.of());
        return new GpuResponses.NodeView("n1", "node1", "127.0.0.1", List.of(device));
    }

    /** 构造带 GPU 进程容器的 inventory；free 按 total-used 计算。 */
    private GpuResponses.NodeView nodeWithContainer(
            long usedMb, String name, String runtimeType, long pid) {
        GpuResponses.ContainerView container = new GpuResponses.ContainerView(
                name, name, name, runtimeType, null, List.of(pid));
        GpuResponses.DeviceView device = new GpuResponses.DeviceView(
                0, "amd", "gfx", 64_000L * MIB, usedMb * MIB,
                (64_000L - usedMb) * MIB, 0, 40, 100, "active",
                OffsetDateTime.now(), List.of(pid), List.of(container));
        return new GpuResponses.NodeView("n1", "node1", "127.0.0.1", List.of(device));
    }

    /** 读取租约状态。 */
    private String state() {
        return jdbc.queryForObject("SELECT state FROM gpu_lease WHERE id=?",
                String.class, LEASE_ID);
    }
    @Test
    void leaseViewIncludesActualAndDeviceUsage() {
        insertLease();
        jdbc.update("INSERT INTO gpu_device (id, tenant_id, node_id, device_index, vendor,"
                + " vram_total_bytes, vram_used_bytes, vram_free_bytes)"
                + " VALUES (1, 0, 'n1', 0, 'amd', ?, ?, 0)",
                64L * 1024 * MIB, 10L * 1024 * MIB);
        jdbc.update("INSERT INTO gpu_allocation (id, tenant_id, runtime_type, task_id, node_id,"
                + " device_indexes, vram_used_bytes, status)"
                + " VALUES (2, 0, 'translation-llm-worker', 'translation:test', 'n1',"
                + " ARRAY[0], ?, 'running')", 2L * 1024 * MIB);
        var view = service.leaseViews(TENANT, "ACTIVE", 10).stream()
                .filter(item -> item.id() == LEASE_ID).findFirst().orElseThrow();
        assertEquals(2048L, view.actualMb());
        assertEquals(10240L, view.deviceUsedMb());
        assertEquals(65536L, view.deviceTotalMb());
    }

    @Test
    void searchLeasesByTaskContext() {
        insertLease();
        jdbc.update("""
                INSERT INTO gpu.gpu_task_context
                  (tenant_id, task_id, runtime_type, worker_id, kind, title, subtitle, phase,
                   progress, actual_vram_mb, peak_vram_mb, started_at, updated_at)
                VALUES (0, 'translation:test', 'translation-llm-worker', 'w1', 'translation',
                        '翻译模型驻留', 'translate context', 'running', 30, 1024, 2048, now(), now())
                """);
        var page = service.searchLeaseViews(TENANT, "ACTIVE", 1, 20, "翻译模型");
        assertEquals(1, page.total());
        assertEquals(LEASE_ID, page.records().get(0).id());
    }

    @Test
    void supersedesOrphanWhenNewActiveLeaseExists() {
        insertLease();
        OffsetDateTime old = OffsetDateTime.now().minusMinutes(10);
        jdbc.update("""
                INSERT INTO gpu_lease
                  (id, tenant_id, task_id, worker_id, runtime_type, node_id, device_index,
                   required_mb, priority, state, fencing_token, expires_at, heartbeat_at,
                   ttl_seconds, lease_type, orphaned_at, created_at, updated_at)
                VALUES (9002, 0, 'translation:test', 'w1', 'translation-llm-worker', 'n1', 0,
                        4096, 50, 'ORPHANED', 'old-token', ?, ?, 900, 'TASK', ?, ?, ?)
                """, old.plusMinutes(5), old, old, old, old);
        new com.maas.scheduler.app.service.GpuOrphanSupersedeJob(jdbc, service, true).supersede();
        assertEquals("RELEASED", jdbc.queryForObject(
                "SELECT state FROM gpu_lease WHERE id=9002", String.class));
    }

    @Test
    void loadedImagegenLeaseDoesNotBlockTranslation() {
        insertImagegenLease();
        when(query.latest()).thenReturn(List.of(nodeWithContainer(
                40_000, "platform:imagegen-worker", "imagegen-worker", 123L)));
        GpuLeaseResponse lease = service.acquire(TENANT, new GpuLeaseRequest(
                "translation:resident-test", "translation-llm-worker",
                "translation-llm-worker", 12_288, 30, 900, 0, "RESIDENCY", null, false));
        assertEquals("RESERVED", lease.state());
    }

    @Test
    void loadedTranslationLeaseDoesNotBlockImagegen() {
        insertLease();
        when(query.latest()).thenReturn(List.of(nodeWithContainer(
                12_288, "platform:translation-llm-worker", "translation-llm-worker", 124L)));
        GpuLeaseResponse lease = service.acquire(TENANT, new GpuLeaseRequest(
                "imagegen:resident-test", "imagegen-worker-1",
                "imagegen-worker", 38_388, 50, 900, 0, "RESIDENCY", null, false));
        assertEquals("RESERVED", lease.state());
    }

    @Test
    void exclusiveLeaseQueuesWhenDeviceHasActiveLease() {
        insertLease();
        when(query.latest()).thenReturn(List.of(freeNode()));
        GpuLeaseResponse lease = service.acquire(TENANT, new GpuLeaseRequest(
                "compress:test", "model-compressor", "model-compressor",
                8_192, 40, 900, 5_000, "TASK", "n1", true));
        assertEquals("QUEUED", lease.state());
    }

    @Test
    void exclusiveLeaseIgnoresWorkerBaseReservations() {
        insertWorkerBaseLease();
        when(query.latest()).thenReturn(List.of(freeNode()));
        GpuLeaseResponse lease = service.acquire(TENANT, new GpuLeaseRequest(
                "compress:worker-base", "model-compressor", "model-compressor",
                8_192, 40, 900, 5_000, "TASK", "n1", true));
        assertEquals("RESERVED", lease.state());
    }

    @Test
    void queueTimeoutRecordsLeaseTimeoutEvent() {
        insertQueuedLease();
        service.reapExpired();
        assertEquals("EXPIRED", jdbc.queryForObject(
                "SELECT state FROM gpu_lease WHERE id=9004", String.class));
        Long count = jdbc.queryForObject("""
                SELECT count(*) FROM gpu_event
                WHERE type='lease' AND phase='lease_timeout' AND lease_id=9004
                """, Long.class);
        assertTrue(count != null && count == 1);
    }

    @Test
    void adminCancelQueuedLease() {
        insertQueuedLease();
        service.cancelQueuedLease(TENANT, 9004L, "admin test");
        assertEquals("CANCELLED", jdbc.queryForObject(
                "SELECT state FROM gpu_lease WHERE id=9004", String.class));
    }

    @Test
    void reacquireSameTaskDuringReleasingClosesOldLease() {
        insertLease();
        jdbc.update("UPDATE gpu_lease SET state='RELEASING', release_requested_at=now() WHERE id=9001");
        when(query.nodes()).thenReturn(List.of(freeNode()));
        when(query.latest()).thenReturn(List.of(freeNode()));

        GpuLeaseResponse lease = service.acquire(TENANT, new GpuLeaseRequest(
                "translation:test", "w1", "translation-llm-worker",
                4096, 30, 900, 0, "RESIDENCY", null, false));

        assertEquals("RESERVED", lease.state());
        assertEquals("RELEASED", jdbc.queryForObject(
                "SELECT state FROM gpu_lease WHERE id=9001", String.class));
    }

    @Test
    void releaseAcceptsObservedDropWithinThreshold() {
        insertLease();
        jdbc.update("UPDATE gpu_lease SET release_baseline_mb=13366, observed_mb=11980 WHERE id=9001");
        when(query.nodes()).thenReturn(List.of(node(1_396)));
        service.release(LEASE_ID, TOKEN, "idle_ttl", 11_980L);
        service.verifyReleases();
        assertEquals("RELEASED", state());
    }

    @Test
    void observedMismatchRecordsEvent() {
        insertLease();
        when(query.nodes()).thenReturn(List.of(node(10_000)), List.of(node(2_000)));
        service.release(LEASE_ID, TOKEN, "model_unloaded", 3_000L);
        service.verifyReleases();
        assertEquals("RELEASED", state());
        Long count = jdbc.queryForObject(
                "SELECT count(*) FROM gpu_event WHERE type='observed_mismatch' AND node_id='n1'",
                Long.class);
        assertTrue(count != null && count >= 1, "observedMb 与实际释放量偏差应写事件");
    }

    @Test
    void releaseWritesClosedLoopTimeline() {
        insertLease();
        when(query.nodes()).thenReturn(List.of(node(10_000)), List.of(node(2_000)));
        service.release(LEASE_ID, TOKEN, "model_unloaded", 3_000L);
        service.verifyReleases();
        TenantContext.set(TENANT);
        try {
            var timeline = new GpuQueryService(jdbc).leaseTimeline(LEASE_ID);
            assertTrue(timeline.stream().anyMatch(e -> "release_requested".equals(e.phase())));
            assertTrue(timeline.stream().anyMatch(e -> "released".equals(e.phase())));
        } finally {
            TenantContext.clear();
        }
    }

}
