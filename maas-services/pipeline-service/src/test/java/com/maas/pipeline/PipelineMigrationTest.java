/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * pipeline schema 迁移验证。
 *
 * <p>分层：test。真实 PostgreSQL + Flyway，不启动 Spring 上下文。</p>
 */
@Testcontainers
class PipelineMigrationTest {

    /** 测试数据库。 */
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas").withUsername("maas").withPassword("maas");

    @Test
    void migratesPipelineSchema() throws Exception {
        PGSimpleDataSource ds = new PGSimpleDataSource();
        ds.setUrl(POSTGRES.getJdbcUrl());
        ds.setUser(POSTGRES.getUsername());
        ds.setPassword(POSTGRES.getPassword());
        Flyway flyway = Flyway.configure()
                .dataSource(ds)
                .schemas("pipeline")
                .defaultSchema("pipeline")
                .createSchemas(true)
                .locations("classpath:db/migration")
                .load();
        flyway.migrate();

        Set<String> tables = new HashSet<>();
        try (Connection connection = ds.getConnection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT table_name FROM information_schema.tables WHERE table_schema='pipeline'")) {
            while (rs.next()) {
                tables.add(rs.getString(1));
            }
        }
        assertTrue(tables.contains("pipeline_run"));
        assertTrue(tables.contains("pipeline_stage"));
        assertTrue(tables.contains("pipeline_stage_event"));
        assertTrue(tables.contains("pipeline_run_preflight"));
        assertTrue(tables.contains("pipeline_run_log"));
        assertTrue(tables.contains("pipeline_template"));
        assertTrue(tables.contains("pipeline_cost_center"));
        assertTrue(tables.contains("pipeline_budget"));
        assertTrue(tables.contains("pipeline_approval_rule"));
        assertTrue(tables.contains("pipeline_run_approval"));
        assertTrue(tables.contains("pipeline_trigger"));
        assertEquals(12, tables.size()); // 11 业务表 + flyway_schema_history
    }
}
