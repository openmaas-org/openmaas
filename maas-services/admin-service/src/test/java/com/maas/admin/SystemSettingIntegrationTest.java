/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin;

import com.maas.admin.app.service.OverviewService;
import com.maas.admin.app.service.SystemSettingService;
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

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 系统设置（加密/掩码/明文读取）与概览集成测试。
 */
@SpringBootTest
@Testcontainers
class SystemSettingIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_setting").withUsername("maas").withPassword("maas");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        String url = POSTGRES.getJdbcUrl();
        registry.add("spring.datasource.url", () ->
                url.contains("?") ? url + "&stringtype=unspecified&currentSchema=admin"
                        : url + "?stringtype=unspecified&currentSchema=admin");
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("maas.admin.secret", () -> "test-admin-secret");
    }

    @Autowired
    private SystemSettingService settingService;

    @Autowired
    private OverviewService overviewService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("设置 upsert + 敏感项加密掩码 + 明文读取")
    void settingsEncryptAndMask() {
        settingService.update(0L, Map.of(
                "mirror.hf", "https://hf-mirror.com",
                "token.hf", "hf_secret_token_123",
                "token.modelscope", "ms_secret_token_456"));

        var items = settingService.list(0L);
        String hfMirror = items.stream().filter(i -> i.key().equals("mirror.hf"))
                .findFirst().orElseThrow().value();
        assertEquals("https://hf-mirror.com", hfMirror);

        String tokenMasked = items.stream().filter(i -> i.key().equals("token.hf"))
                .findFirst().orElseThrow().value();
        assertFalse(tokenMasked.contains("secret"));
        assertTrue(tokenMasked.startsWith("hf_s") && tokenMasked.endsWith("_123"));

        assertEquals("hf_secret_token_123", settingService.resolve(0L, "token.hf"));
        assertEquals("ms_secret_token_456", settingService.resolve(0L, "token.modelscope"));

        String cipher = jdbc.queryForObject(
                "SELECT config_value FROM system_setting WHERE tenant_id=0 AND config_key='token.hf'",
                String.class);
        assertNotEquals("hf_secret_token_123", cipher);
        String msCipher = jdbc.queryForObject(
                "SELECT config_value FROM system_setting WHERE tenant_id=0 AND config_key='token.modelscope'",
                String.class);
        assertNotEquals("ms_secret_token_456", msCipher);
    }

    @Test
    @DisplayName("概览统计")
    void overviewCounts() {
        OverviewService.Overview o = overviewService.overview(0L);
        assertTrue(o.tenantCount() >= 1);
        assertTrue(o.userCount() >= 1);
        assertEquals(4, o.roleCount());
    }
}
