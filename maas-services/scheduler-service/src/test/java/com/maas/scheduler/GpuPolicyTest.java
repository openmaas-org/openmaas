/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler;

import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.scheduler.adapter.web.dto.GpuPolicyUpdateRequest;
import com.maas.scheduler.adapter.web.dto.GpuResponses;
import com.maas.scheduler.app.service.GpuPolicyService;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * GPU 策略服务测试（M2-①）：upsert、生效解析、幂等与非法范围。
 */
@Testcontainers
class GpuPolicyTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas").withUsername("maas").withPassword("maas");

    static GpuPolicyService service;

    @BeforeAll
    static void setup() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("gpu").defaultSchema("gpu").createSchemas(true)
                .locations("classpath:db/migration").load().migrate();
        DriverManagerDataSource ds = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl() + "?currentSchema=gpu",
                POSTGRES.getUsername(), POSTGRES.getPassword());
        service = new GpuPolicyService(new JdbcTemplate(ds));
        TenantContext.set(0L);
    }

    @Test
    void upsertEffectiveAndIdempotent() {
        // 默认（无策略）
        GpuResponses.PolicyView def = service.effective("global", null);
        assertEquals(0, def.idleTtlSeconds());
        assertFalse(def.wakeOnRequest());

        // 全局策略
        service.upsert("global", new GpuPolicyUpdateRequest(null, 300, false, 2, false));
        assertEquals(300, service.effective("global", null).idleTtlSeconds());

        // 端点覆盖优先
        service.upsert("endpoint", new GpuPolicyUpdateRequest("ep-1", 60, true, 1, false));
        GpuResponses.PolicyView ep = service.effective("endpoint", "ep-1");
        assertEquals(60, ep.idleTtlSeconds());
        assertTrue(ep.wakeOnRequest());
        // 未配置的端点回落到全局
        assertEquals(300, service.effective("endpoint", "ep-x").idleTtlSeconds());

        // 幂等：再次 upsert 不新增行
        int before = service.list().size();
        service.upsert("global", new GpuPolicyUpdateRequest(null, 600, false, 3, false));
        assertEquals(before, service.list().size());
        assertEquals(600, service.effective("global", null).idleTtlSeconds());

        // 非法 scope
        assertThrows(BizException.class,
                () -> service.upsert("bad", new GpuPolicyUpdateRequest(null, 1, false, 1, false)));
    }
}
