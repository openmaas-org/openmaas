/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * gpu schema 迁移测试：Flyway 在 Testcontainers PostgreSQL 上建表并可查询。
 *
 * <p>分层：test。验证 gpu_device/gpu_allocation/gpu_event 三表与关键列/唯一索引。</p>
 */
@Testcontainers
class GpuSchemaMigrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas").withUsername("maas").withPassword("maas");

    @Test
    void migrateCreatesGpuTables() throws Exception {
        Flyway flyway = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("gpu").defaultSchema("gpu").createSchemas(true)
                .locations("classpath:db/migration")
                .load();
        flyway.migrate();

        try (Connection conn = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             Statement st = conn.createStatement()) {
            Set<String> tables = new HashSet<>();
            try (ResultSet rs = st.executeQuery(
                    "SELECT table_name FROM information_schema.tables WHERE table_schema='gpu'")) {
                while (rs.next()) {
                    tables.add(rs.getString(1));
                }
            }
            assertTrue(tables.containsAll(Set.of("gpu_device", "gpu_allocation", "gpu_event", "gpu_event_archive", "gpu_policy", "gpu_lease", "gpu_reservation", "gpu_break_glass", "gpu_worker_stats")),
                    () -> "missing tables: " + tables);

            assertTrue(hasColumn(st, "gpu_device", "vram_total_bytes"));
            assertTrue(hasColumn(st, "gpu_device", "state"));
            assertTrue(hasColumn(st, "gpu_allocation", "priority"));
            assertTrue(hasColumn(st, "gpu_allocation", "vram_used_bytes"));
            assertTrue(hasColumn(st, "gpu_allocation", "last_active_at"));
            assertTrue(hasColumn(st, "gpu_event", "type"));
            assertTrue(hasColumn(st, "gpu_policy", "idle_ttl_seconds"));
            assertTrue(hasColumn(st, "gpu_policy", "wake_on_request"));
            assertTrue(hasColumn(st, "gpu_lease", "required_mb"));
            assertTrue(hasColumn(st, "gpu_lease", "fencing_token"));
            assertTrue(hasColumn(st, "gpu_lease", "queued_at"));
            assertTrue(hasColumn(st, "gpu_lease", "ttl_seconds"));
            assertTrue(hasColumn(st, "gpu_lease", "lease_type"));
            assertTrue(hasColumn(st, "gpu_lease", "release_baseline_mb"));
            assertTrue(hasColumn(st, "gpu_lease", "release_requested_at"));
            assertTrue(hasColumn(st, "gpu_lease", "orphaned_at"));
            assertTrue(hasColumn(st, "gpu_lease", "break_glass"));
            assertTrue(hasColumn(st, "gpu_device", "unmanaged_allowance_mb"));
            assertTrue(hasColumn(st, "gpu_worker_stats", "cache_hits"));
            assertTrue(hasColumn(st, "gpu_worker_stats", "guard_unloads"));
            assertTrue(hasColumn(st, "gpu_qos_demand", "node_id"));
            assertTrue(hasColumn(st, "gpu_qos_demand", "device_index"));
            assertTrue(hasColumn(st, "gpu_qos_demand", "pool"));
            assertTrue(hasColumn(st, "gpu_qos_demand", "priority"));
            assertTrue(hasColumn(st, "gpu_qos_demand", "deadline_at"));
            assertTrue(hasColumn(st, "gpu_qos_demand", "reason"));
            assertTrue(hasColumn(st, "gpu_event", "correlation_id"));
            assertTrue(hasColumn(st, "gpu_event", "lease_id"));
            assertTrue(hasColumn(st, "gpu_event", "phase"));
            assertTrue(hasColumn(st, "gpu_event_archive", "lease_id"));
            assertTrue(hasColumn(st, "gpu_reservation", "reserved_mb"));
            assertTrue(hasColumn(st, "gpu_break_glass", "budget_mb"));
            assertEquals(1, countIndex(st, "idx_gpu_lease_releasing"));
            assertEquals(1, countIndex(st, "idx_gpu_qos_scope"));

            // 唯一索引：节点内卡序号唯一、任务分配唯一
            assertEquals(1, countIndex(st, "uk_gpu_device"));
            assertEquals(1, countIndex(st, "uk_gpu_allocation"));
            assertEquals(1, countIndex(st, "uk_gpu_policy"));
        }
    }

    private boolean hasColumn(Statement st, String table, String column) throws Exception {
        try (ResultSet rs = st.executeQuery(
                "SELECT 1 FROM information_schema.columns WHERE table_schema='gpu' AND table_name='"
                        + table + "' AND column_name='" + column + "'")) {
            return rs.next();
        }
    }

    private int countIndex(Statement st, String indexName) throws Exception {
        try (ResultSet rs = st.executeQuery(
                "SELECT count(*) FROM pg_indexes WHERE schemaname='gpu' AND indexname='"
                        + indexName + "'")) {
            rs.next();
            return rs.getInt(1);
        }
    }
}
