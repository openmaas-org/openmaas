/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler;

import com.maas.common.core.result.PageResult;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.scheduler.adapter.web.dto.GpuPolicyUpdateRequest;
import com.maas.scheduler.adapter.web.dto.GpuResponses;
import com.maas.scheduler.app.service.GpuAlertContextBuilder;
import com.maas.scheduler.app.service.GpuAlertService;
import com.maas.scheduler.app.service.GpuEventService;
import com.maas.scheduler.app.service.GpuKillService;
import com.maas.scheduler.app.service.GpuIngestService;
import com.maas.scheduler.app.service.GpuPolicyService;
import com.maas.scheduler.app.service.GpuQueryService;
import com.maas.scheduler.app.service.GpuUsageService;
import com.maas.scheduler.app.service.GpuObservabilityService;
import com.maas.scheduler.app.service.GpuWorkerStatsService;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * GPU 摄入 → 只读查询集成测试（Testcontainers + Flyway）。
 *
 * <p>分层：test。验证 GPU_REGISTER/GPU_REPORT/NODE_STATUS.tasks 落库与查询/事件。</p>
 */
@Testcontainers
class GpuIngestQueryTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas").withUsername("maas").withPassword("maas");

    static JdbcTemplate jdbc;
    static GpuIngestService ingest;
    static GpuQueryService query;
    static GpuPolicyService policy;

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
        policy = new GpuPolicyService(jdbc);
        ingest = new GpuIngestService(jdbc, policy);
        query = new GpuQueryService(jdbc);
        TenantContext.set(0L);
    }

    @Test
    void registerReportQueryAndRelease() {
        // 1) GPU_REGISTER：注册 1 卡
        ingest.onRegister("solomon-395", new WsPayloads.GpuRegister(
                "solomon-395", "192.0.2.100", "7.2.53211",
                List.of(new WsPayloads.GpuDeviceInfo(0, "amd", "gfx1151", 68719476736L, null))));

        // 2) GPU_REPORT：更新指标 + 容器占用
        ingest.onReport("solomon-395", new WsPayloads.GpuReport("solomon-395", "192.0.2.100", List.of(
                new WsPayloads.GpuDeviceReport(0, 68719476736L, 8000000000L, 60719476736L,
                        12, 48, 35, "active",
                        List.of(new WsPayloads.GpuContainerUsage(
                                "maas-model-inference-worker", List.of(274L), 8000000000L,
                                "2104", "model-inference-worker")), null, null, null, null, null, null, null, null, null, null, null, null)), null));

        // 3) 集群视图
        List<GpuResponses.NodeView> nodes = query.nodes();
        GpuResponses.NodeView node = nodes.stream()
                .filter(n -> "solomon-395".equals(n.hostname())).findFirst().orElseThrow();
        assertEquals("192.0.2.100", node.ipAddress());
        GpuResponses.DeviceView device = node.gpus().get(0);
        assertEquals(68719476736L, device.vramTotalBytes());
        assertEquals(8000000000L, device.vramUsedBytes());
        assertEquals(1, device.containers().size());

        // 4) 任务分配视图
        PageResult<GpuResponses.AllocationView> allocations = query.allocations(null, "running", 1, 20);
        GpuResponses.AllocationView alloc = allocations.records().stream()
                .filter(a -> "2104".equals(a.taskId())).findFirst().orElseThrow();
        assertEquals("model-inference-worker", alloc.runtimeType());
        assertEquals("2104", alloc.taskId());
        assertEquals(List.of(0), alloc.deviceIndexes());
        assertNotNull(query.allocation(alloc.id()));

        // 5) alloc 事件
        assertTrue(query.events("alloc", null, 1, 20).total() >= 1);

        // 6) NODE_STATUS 未上报 → 释放 + release 事件
        ingest.onNodeStatus("solomon-395", "model-inference-worker", List.of());
        GpuResponses.AllocationView released = query.allocation(alloc.id());
        assertEquals("released", released.status());
        assertNotNull(released.releasedAt());
        assertTrue(query.events("release", null, 1, 20).total() >= 1);
    }

    @Test
    void containerSnapshotKeepsOnlyGpuActivePids() {
        ingest.onRegister("snapshot-node", new WsPayloads.GpuRegister("snapshot-node", null, null,
                List.of(new WsPayloads.GpuDeviceInfo(0, "amd", "gfx1151", 1024L, null))));
        ingest.onReport("snapshot-node", new WsPayloads.GpuReport("snapshot-node", null, List.of(
                new WsPayloads.GpuDeviceReport(0, 1024L, 512L, 512L, 10, 40, 20, "active",
                        List.of(
                                // 驱动采集的 GPU 活跃 PID 汇总项
                                new WsPayloads.GpuContainerUsage("gpu-processes",
                                        List.of(1L, 100L, 101L), null, null, null),
                                // 容器内还有非 GPU 进程 999，应被过滤
                                new WsPayloads.GpuContainerUsage("platform:model-inference-worker",
                                        List.of(100L, 999L, 1L), null, null, null),
                                // 未匹配到 GPU PID 的容器不进入快照
                                new WsPayloads.GpuContainerUsage("idle-container",
                                        List.of(999L), null, null, null)),
                        null, null, null, null, null, null, null, null, null, null, null, null)), null));

        GpuResponses.DeviceView device = query.device("snapshot-node", 0);
        assertNotNull(device);
        assertEquals(List.of(100L, 101L), device.pids());
        GpuResponses.ContainerView worker = device.containers().stream()
                .filter(c -> "platform:model-inference-worker".equals(c.name()))
                .findFirst().orElseThrow();
        assertEquals(List.of(100L), worker.pids());
        assertTrue(device.containers().stream().noneMatch(c -> "idle-container".equals(c.name())));
        // GPU 活跃但未关联容器的 PID 以“GPU 进程”降级展示
        GpuResponses.ContainerView unmapped = device.containers().stream()
                .filter(c -> "GPU 进程".equals(c.name())).findFirst().orElseThrow();
        assertEquals(List.of(101L), unmapped.pids());
        assertEquals(0, query.allocations(null, "running", 1, 20).records().stream()
                .filter(a -> "snapshot-node".equals(a.nodeId())).count());
    }

    @Test
    void eventGroupsCollapseUnloadChain() {
        jdbc.update("""
                INSERT INTO gpu.gpu_event
                  (id, tenant_id, type, phase, lease_id, task_id, worker_id, node_id,
                   actor, reason, detail_json, source, created_at)
                VALUES
                  (99001, 0, 'lease', 'release_requested', 9001,
                   'imagegen:group-node:sha256:test', 'group-node', 'group-node', 'system',
                   'idle_ttl', '{}'::jsonb, 'scheduler', now() - interval '3 seconds'),
                  (99002, 0, 'resident_unloaded', 'resident_unloaded', 9001,
                   null, 'group-node', 'group-node', 'system', 'idle_ttl', '{}'::jsonb,
                   'runtime', now() - interval '2 seconds'),
                  (99003, 0, 'lease', 'released', 9001,
                   'imagegen:group-node:sha256:test', 'group-node', 'group-node', 'system',
                   'runtime confirmed unload', '{}'::jsonb, 'scheduler', now() - interval '1 second')
                """);

        PageResult<GpuResponses.EventGroupView> groups = query.eventGroups(
                null, "group-node", null, null, false, false, 1, 20);
        assertEquals(1, groups.total());
        assertEquals(1, groups.records().size());
        assertEquals(3, groups.records().get(0).count());
        assertEquals("resident_unloaded", groups.records().get(0).primary().type());
    }

    @Test
    void idleTtlReleaseCreatesTimeoutUnloadEvent() {
        policy.upsert("runtime", new GpuPolicyUpdateRequest("model-inference-worker", 1, false, 2, false));
        String stale = java.time.OffsetDateTime.now().minusSeconds(30).toString();
        ingest.onNodeStatus("node-idle", "model-inference-worker", List.of(
                new WsPayloads.GpuTaskUsage("idle-1", "model-inference-worker", 0, 100L, stale)));
        // 上报为空 → 释放，且因空闲超过 idle_ttl=1s 记为 timeout_unload
        ingest.onNodeStatus("node-idle", "model-inference-worker", List.of());
        PageResult<GpuResponses.AllocationView> released =
                query.allocations("model-inference-worker", "released", 1, 20);
        assertEquals(1, released.total());
        assertEquals("idle_ttl", released.records().get(0).reason());
        assertTrue(query.events("timeout_unload", "node-idle", 1, 20).total() >= 1);
        // 设备状态置 unloaded（该卡无运行分配）时不应影响其他卡；此处仅断言无异常
        policy.upsert("runtime", new GpuPolicyUpdateRequest("model-inference-worker", 0, false, 2, false));
    }

    @Test
    void metricHistoryQueryReturnsPoints() {
        ingest.onRegister("metric-node", new WsPayloads.GpuRegister("metric-node", null, null,
                List.of(new WsPayloads.GpuDeviceInfo(0, "amd", "gfx1151", 68719476736L, null))));
        ingest.onReport("metric-node", new WsPayloads.GpuReport("metric-node", null, List.of(
                new WsPayloads.GpuDeviceReport(0, 68719476736L, 8000000000L, 60719476736L,
                        42, 55, 33, "active", List.of(),
                        null, null, 11.6f, 42.0f, 55.0f, 33.0f, null, null, 4, null, null, null)), 7L));

        List<GpuResponses.MetricPoint> points = query.metrics("metric-node", 0, 0L, System.currentTimeMillis() + 60000L, 15);
        assertTrue(points.size() >= 1, "应写入至少一个时序点");
        assertNotNull(points.get(0).time());
        assertTrue(query.latest().size() >= 1);
    }

    @Test
    void aggregation1mPowersLargeRangeQuery() {
        jdbc.update("INSERT INTO gpu.gpu_metric (time, tenant_id, node_id, device_index, util_percent,"
                + " vram_used_bytes, memory_utilization, temp_c, power_w, health)"
                + " VALUES (date_trunc('minute', now()) - interval '1 minute', 0, 'agg-node', 0,"
                + " 42, 8000000000, 11.6, 55, 33, 'healthy')");
        new com.maas.scheduler.app.service.GpuMetricAggregationJob(jdbc, 3, 30).aggregate();
        List<GpuResponses.MetricPoint> pts =
                query.metrics("agg-node", 0, 0L, System.currentTimeMillis() + 60000L, 60);
        assertTrue(pts.size() >= 1, "聚合表应支撑 step=60 查询");
        assertNotNull(pts.get(0).gpuUtilization());
        var summaries = query.metricSummaries(15, 16);
        assertTrue(summaries.stream().anyMatch((item) -> "agg-node".equals(item.nodeId())
                && item.utilization() != null && !item.utilization().isEmpty()),
                "卡片摘要应返回聚合序列");
    }

    private static GpuAlertContextBuilder alertContextBuilder() {
        return new GpuAlertContextBuilder(new GpuUsageService(jdbc, query),
                "http://127.0.0.1:18080", "http://127.0.0.1:18080/runbook", "test");
    }

    private static com.maas.scheduler.app.service.GpuAlertNotifier newNotifier() {
        org.springframework.beans.factory.ObjectProvider<org.springframework.mail.javamail.JavaMailSender> noop =
                new org.springframework.beans.factory.ObjectProvider<>() {
                    @Override
                    public org.springframework.mail.javamail.JavaMailSender getObject() {
                        throw new UnsupportedOperationException();
                    }

                    @Override
                    public org.springframework.mail.javamail.JavaMailSender getObject(Object... args) {
                        throw new UnsupportedOperationException();
                    }

                    @Override
                    public org.springframework.mail.javamail.JavaMailSender getIfAvailable() {
                        return null;
                    }

                    @Override
                    public org.springframework.mail.javamail.JavaMailSender getIfUnique() {
                        return null;
                    }
                };
        return new com.maas.scheduler.app.service.GpuAlertNotifier(noop, "", "", "", "");
    }

    @Test
    void gpuKillValidatesAndAudits() {
        // 先由上报建立 running 分配（含 pid 274）
        ingest.onRegister("kill-node", new WsPayloads.GpuRegister("kill-node", null, null,
                List.of(new WsPayloads.GpuDeviceInfo(0, "amd", "gfx1151", 1L, null))));
        ingest.onReport("kill-node", new WsPayloads.GpuReport("kill-node", null, List.of(
                new WsPayloads.GpuDeviceReport(0, 100L, 50L, 50L, 10, 40, 20, "active",
                        List.of(new WsPayloads.GpuContainerUsage("c", List.of(274L), 50L, "t1", "model-inference-worker")),
                        null, null, null, null, null, null, null, null, null, null, null, null)), 1L));

        com.maas.scheduler.app.port.GpuCommandSender sender = (n, d, p, s) -> true;
        GpuKillService kill = new GpuKillService(jdbc, sender, true);
        assertTrue(kill.kill("kill-node", 0, List.of(274L), "TERM"));
        Long kills = jdbc.queryForObject("SELECT count(*) FROM gpu.gpu_event WHERE type='kill' AND node_id='kill-node'",
                Long.class);
        assertTrue(kills != null && kills >= 1, "应写 kill 审计事件");
        org.junit.jupiter.api.Assertions.assertThrows(com.maas.common.core.exception.BizException.class,
                () -> kill.kill("kill-node", 0, List.of(99999L), "TERM"));
    }

    @Test
    void alertRuleFiresAndResolves() throws InterruptedException {
        GpuAlertService alert = new GpuAlertService(jdbc, newNotifier(), alertContextBuilder());
        alert.saveRule(null, new GpuAlertService.Rule(null, null, "temp-high", "temp_c", ">", 50, 1,
                "warning", "webhook", null, "all", null, null, true, null));

        // 命中 → firing
        jdbc.update("INSERT INTO gpu.gpu_metric (time, tenant_id, node_id, device_index, temp_c, health)"
                + " VALUES (now(), 0, 'alert-node', 0, 60, 'healthy')");
        alert.evaluate();
        assertTrue(alert.listEvents("firing", 1, 20).total() >= 1, "应触发告警");
        String context = jdbc.queryForObject("SELECT context_json::text FROM gpu.gpu_alert_event"
                + " WHERE status='firing' ORDER BY created_at DESC LIMIT 1", String.class);
        assertTrue(context.matches("(?s).*\"firedAt\"\\s*:\\s*\"\\d{4}-.*"),
                "上下文时间应序列化为 ISO 字符串");
        assertTrue(context.contains("/gpu/allocations"), "上下文应包含处置链接");

        // 窗口过期 → resolved
        Thread.sleep(1200);
        alert.evaluate();
        assertTrue(alert.listEvents("resolved", 1, 20).total() >= 1, "应恢复");
    }
    @Test
    void leaseTimeoutEventAlertUsesTypeAndPhase() {
        GpuAlertService alert = new GpuAlertService(jdbc, newNotifier(), alertContextBuilder());
        alert.saveRule(null, new GpuAlertService.Rule(null, null, "lease-timeout",
                "lease_timeout_count", ">", 0, 300, "warning", "webhook", null,
                "all", null, null, true, null));
        GpuEventService events = new GpuEventService(jdbc);
        events.recordLease(0L, "lease_timeout", null, "translation:t1", "translation:t1",
                "translation-llm-worker", "timeout-node", 0, "system",
                "queue wait exhausted", java.util.Map.of("queueWaitMs", 300000L));
        alert.evaluate();
        assertTrue(alert.listEvents("firing", 1, 20).total() >= 1);
    }

    @Test
    void eventAlertAndObservabilitySummary() throws InterruptedException {
        GpuAlertService alert = new GpuAlertService(jdbc, newNotifier(), alertContextBuilder());
        alert.saveRule(null, new GpuAlertService.Rule(null, null, "idle-event", "idle_unload_count",
                ">", 0, 1, "info", "webhook", null, "all", null, null, true, null));
        GpuEventService events = new GpuEventService(jdbc);
        events.record(0L, "idle_unload", "obs-node", null, "system", "idle_ttl",
                java.util.Map.of("taskId", "t1"));
        alert.evaluate();
        assertTrue(alert.listEvents("firing", 1, 20).total() >= 1, "事件规则应触发");

        GpuWorkerStatsService stats = new GpuWorkerStatsService(jdbc);
        stats.upsert(0L, "obs-node", "w1", 1, 9, 3, 2, 1, 1);
        GpuResponses.ObservabilityView summary =
                new GpuObservabilityService(jdbc).summary(0L, 24);
        assertEquals(9, summary.cache().hits());
        assertEquals(3, summary.cache().misses());
        assertTrue(summary.cache().hitRate() > 0.7);
        assertEquals(1, summary.workers().size());
        assertTrue(summary.idleUnloads() >= 1);

        Thread.sleep(1200);
        alert.evaluate();
        assertTrue(alert.listEvents("resolved", 1, 20).total() >= 1, "事件窗口过期应恢复");
    }

}
