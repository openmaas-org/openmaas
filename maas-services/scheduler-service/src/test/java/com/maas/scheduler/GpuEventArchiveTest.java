/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler;

import com.maas.common.core.tenant.TenantContext;
import com.maas.scheduler.app.service.GpuEventArchiveService;
import com.maas.scheduler.app.service.GpuQueryService;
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

/** GPU 事件热表/归档表迁移测试。 */
@Testcontainers
class GpuEventArchiveTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas").withUsername("maas").withPassword("maas");

    private JdbcTemplate jdbc;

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
        TenantContext.set(0L);
    }

    @Test
    void movesOnlyEventsOlderThanRetentionWindow() {
        jdbc.update("""
                INSERT INTO gpu_event (id, tenant_id, type, node_id, created_at)
                VALUES (1, 0, 'lease', 'old-node', now() - interval '100 days'),
                       (2, 0, 'lease', 'new-node', now())
                """);
        GpuEventArchiveService archive = new GpuEventArchiveService(jdbc, 90, 100);
        assertEquals(1, archive.archiveOnce());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM gpu_event", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM gpu_event_archive", Integer.class));
        assertTrue(new GpuQueryService(jdbc).events("lease", null, null, null, true, 1, 20)
                .records().stream().anyMatch(e -> "old-node".equals(e.nodeId())));
    }
}
