/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler;

import com.maas.common.core.tenant.TenantContext;
import com.maas.scheduler.adapter.web.dto.GpuBreakGlassRequest;
import com.maas.scheduler.app.service.GpuBreakGlassService;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * break-glass 窗口：开启、自动关闭旧窗口、审计与预算上限。
 */
@Testcontainers
class GpuBreakGlassServiceTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas").withUsername("maas").withPassword("maas");

    private JdbcTemplate jdbc;
    private GpuBreakGlassService service;

    /** 初始化 schema 与 break-glass 服务。 */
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
        TenantContext.set(0L);
        service = new GpuBreakGlassService(jdbc, 8192);
    }

    @Test
    void opensAndClosesWindowWithAudit() {
        var view = service.open(new GpuBreakGlassRequest("drill", 4096, 900));
        assertNotNull(view);
        assertEquals(4096, view.budgetMb());
        assertEquals(0, view.usedMb());
        assertNotNull(service.active(0L));
        Long events = jdbc.queryForObject(
                "SELECT count(*) FROM gpu_event WHERE type='break_glass_open'", Long.class);
        assertEquals(1L, events);
        service.close("done");
        assertNull(service.active(0L));
        Long closed = jdbc.queryForObject(
                "SELECT count(*) FROM gpu_event WHERE type='break_glass_close'", Long.class);
        assertEquals(1L, closed);
    }

    @Test
    void rejectsBudgetAboveCap() {
        assertThrows(RuntimeException.class,
                () -> service.open(new GpuBreakGlassRequest("too-large", 8193, 60)));
    }
}
