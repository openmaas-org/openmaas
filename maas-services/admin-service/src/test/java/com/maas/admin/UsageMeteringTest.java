/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin;

import com.maas.admin.app.service.AlertService;
import com.maas.admin.app.service.MeteringService;
import com.maas.admin.app.service.QuotaService;
import com.maas.admin.app.service.SystemSettingService;
import com.maas.admin.domain.entity.UsageDaily;
import com.maas.admin.domain.repository.UsageRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 计量/成本/配额告警集成测试（跨 schema 数据源）。
 */
@SpringBootTest
@Testcontainers
class UsageMeteringTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_usage").withUsername("maas").withPassword("maas");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        String url = POSTGRES.getJdbcUrl();
        registry.add("spring.datasource.url", () ->
                url.contains("?") ? url + "&stringtype=unspecified&currentSchema=admin"
                        : url + "?stringtype=unspecified&currentSchema=admin");
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MeteringService meteringService;

    @Autowired
    private QuotaService quotaService;

    @Autowired
    private AlertService alertService;

    @Autowired
    private UsageRepository usageRepository;

    @Autowired
    private SystemSettingService settingService;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeAll
    static void initSchemas(@Autowired JdbcTemplate jdbc) {
        jdbc.execute("CREATE SCHEMA IF NOT EXISTS assistant");
        jdbc.execute("CREATE SCHEMA IF NOT EXISTS training");
        jdbc.execute("CREATE SCHEMA IF NOT EXISTS gpu");
        jdbc.execute("CREATE TABLE IF NOT EXISTS assistant.message (id BIGINT PRIMARY KEY,"
                + " tenant_id BIGINT, role VARCHAR(16), content TEXT, prompt_tokens INT,"
                + " completion_tokens INT, created_at TIMESTAMPTZ DEFAULT now(), deleted SMALLINT DEFAULT 0)");
        jdbc.execute("CREATE TABLE IF NOT EXISTS training.training_job (id BIGINT PRIMARY KEY,"
                + " tenant_id BIGINT, status VARCHAR(16), started_at TIMESTAMPTZ, finished_at TIMESTAMPTZ)");
        jdbc.execute("CREATE TABLE IF NOT EXISTS gpu.gpu_allocation (id BIGINT PRIMARY KEY,"
                + " tenant_id BIGINT, status VARCHAR(16), created_at TIMESTAMPTZ, released_at TIMESTAMPTZ)");
    }

    @Test
    @DisplayName("汇总用量/成本 + 配额占比 + 阈值告警")
    void meteringAndQuota() {
        jdbc.update("DELETE FROM assistant.message");
        jdbc.update("DELETE FROM training.training_job");
        jdbc.update("DELETE FROM gpu.gpu_allocation");

        jdbc.update("INSERT INTO assistant.message (id, tenant_id, role, content, prompt_tokens,"
                + " completion_tokens, created_at) VALUES (1, 0, 'user', 'hi', 100, 50, now()),"
                + " (2, 0, 'assistant', 'hello', 20, 30, now())");
        // 固定到当日 10:00–12:00，避免跨午夜导致按天计量断言漂移
        jdbc.update("INSERT INTO training.training_job (id, tenant_id, status, started_at, finished_at)"
                + " VALUES (1, 0, 'succeeded', date_trunc('day', now()) + interval '10 hours',"
                + " date_trunc('day', now()) + interval '12 hours')");
        jdbc.update("INSERT INTO gpu.gpu_allocation (id, tenant_id, status, created_at, released_at)"
                + " VALUES (1, 0, 'released', date_trunc('day', now()) + interval '10 hours',"
                + " date_trunc('day', now()) + interval '12 hours')");

        settingService.update(0L, Map.of(
                "price.assistant.call_yuan", "2",
                "price.assistant.token_k_yuan", "10",
                "price.training.hour_yuan", "100",
                "price.gpu.hour_yuan", "50"));
        ObjectNode quota = objectMapper.createObjectNode();
        quota.put("monthlyCostYuan", 100000);
        quota.put("monthlyTokens", 100);
        quota.put("monthlyGpuHours", 10);
        quotaService.update(0L, quota);

        meteringService.refresh(LocalDate.now());

        Map<String, BigDecimal[]> totals = usageRepository.monthTotals(0L, LocalDate.now().withDayOfMonth(1));
        assertEquals(0, new BigDecimal("200").compareTo(totals.get(UsageDaily.METRIC_ASSISTANT_TOKENS)[0]));
        assertEquals(0, new BigDecimal("2").compareTo(totals.get(UsageDaily.METRIC_ASSISTANT_CALLS)[0]));
        // tokens 成本 = 200/1000*10 = 2 元；GPU = 2h*50 = 100 元
        assertEquals(0, new BigDecimal("2").compareTo(totals.get(UsageDaily.METRIC_ASSISTANT_TOKENS)[1]));
        assertEquals(0, new BigDecimal("100").compareTo(totals.get(UsageDaily.METRIC_GPU_SECONDS)[1]));
        assertTrue(totals.get(UsageDaily.METRIC_TRAINING_SECONDS)[0].doubleValue() > 3500);

        Map<String, Object> view = quotaService.get(0L);
        assertEquals("默认租户", view.get("tenantName"));
        assertEquals(0, new BigDecimal("200").compareTo(
                new BigDecimal(String.valueOf(((Map<?, ?>) view.get("percent")).get("tokens")))));

        assertFalse(alertService.list(0L, true).isEmpty());

        // 可配置默认配额
        settingService.update(0L, Map.of("quota.default.cost_yuan", "500",
                "quota.default.tokens", "2000", "quota.default.gpu_hours", "8"));
        assertEquals(0, new BigDecimal("500").compareTo(quotaService.defaults().monthlyCostYuan()));
        assertEquals(2000L, quotaService.defaults().monthlyTokens());
        assertEquals(8L, quotaService.defaults().monthlyGpuHours());
    }
}
