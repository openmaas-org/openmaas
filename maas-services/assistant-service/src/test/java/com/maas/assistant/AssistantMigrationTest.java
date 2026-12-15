/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant;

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

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * assistant schema 迁移测试：Flyway 在 Testcontainers PostgreSQL 上建表并可查询。
 *
 * <p>分层：test。验证 conversation/message/context_snapshot/model_config 四表与关键列/唯一索引。</p>
 */
@Testcontainers
class AssistantMigrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas").withUsername("maas").withPassword("maas");

    @Test
    void migrateCreatesAssistantTables() throws Exception {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("assistant").defaultSchema("assistant").createSchemas(true)
                .locations("classpath:db/migration")
                .load()
                .migrate();

        try (Connection conn = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             Statement st = conn.createStatement()) {
            Set<String> tables = new HashSet<>();
            try (ResultSet rs = st.executeQuery(
                    "SELECT table_name FROM information_schema.tables WHERE table_schema='assistant'")) {
                while (rs.next()) {
                    tables.add(rs.getString(1));
                }
            }
            assertTrue(tables.containsAll(Set.of(
                    "conversation", "message", "context_snapshot", "model_config")),
                    () -> "missing tables: " + tables);

            assertTrue(hasColumn(st, "message", "prompt_tokens"));
            assertTrue(hasColumn(st, "message", "latency_ms"));
            assertTrue(hasColumn(st, "model_config", "api_key_cipher"));
            assertTrue(hasColumn(st, "model_config", "is_default"));
            assertTrue(hasIndex(st, "uk_model_config_tenant_provider"));
        }
    }

    private static boolean hasColumn(Statement st, String table, String column) throws Exception {
        try (ResultSet rs = st.executeQuery(
                "SELECT 1 FROM information_schema.columns WHERE table_schema='assistant'"
                        + " AND table_name='" + table + "' AND column_name='" + column + "'")) {
            return rs.next();
        }
    }

    private static boolean hasIndex(Statement st, String index) throws Exception {
        try (ResultSet rs = st.executeQuery(
                "SELECT 1 FROM pg_indexes WHERE schemaname='assistant' AND indexname='" + index + "'")) {
            return rs.next();
        }
    }
}
