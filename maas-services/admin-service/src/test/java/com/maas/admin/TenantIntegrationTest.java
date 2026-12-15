/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin;

import com.maas.admin.app.dto.TenantCreateCmd;
import com.maas.admin.app.dto.TenantUpdateCmd;
import com.maas.admin.app.service.TenantService;
import com.maas.admin.adapter.web.AdminWebAssembler;
import com.maas.admin.domain.entity.Tenant;
import com.maas.common.core.exception.BizException;
import com.maas.common.web.security.UserContext;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 租户管理集成测试。
 */
@SpringBootTest
@Testcontainers
class TenantIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_tenant").withUsername("maas").withPassword("maas");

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
    private TenantService tenantService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("租户选项：平台管理员全部 / 租户管理员本租户")
    void tenantOptionsByRole() {
        UserContext.set(new UserContext("u1", "admin", UserContext.ROLE_PLATFORM_ADMIN, 0L));
        assertTrue(tenantService.options().size() >= 1);
        UserContext.set(new UserContext("u2", "ta", "TENANT_ADMIN", 0L));
        assertEquals(1, tenantService.options().size());
        UserContext.clear();
    }

    @Test
    @DisplayName("租户创建/分页/更新/编码唯一 + 审计")
    void tenantCrud() {
        String code = "t-" + System.nanoTime();
        Tenant tenant = tenantService.create(new TenantCreateCmd(code, null, "测试租户", "描述", "{\"maxTokens\":1000}", "OBSERVER"));
        assertEquals(Tenant.STATUS_ACTIVE, tenant.getStatus());

        assertTrue(tenantService.page(code, null, 1, 10).total() >= 1);

        Tenant updated = tenantService.update(tenant.getId(),
                new TenantUpdateCmd("测试租户改名", null, Tenant.STATUS_DISABLED, null, "新描述", "TRAINER"));
        assertEquals("测试租户改名", updated.getName());
        assertEquals(Tenant.STATUS_DISABLED, updated.getStatus());
        // 回归：视图换位（status/description 不得互换）
        var view = AdminWebAssembler.toResponse(updated);
        assertEquals(Tenant.STATUS_DISABLED, view.status());
        assertEquals("新描述", view.description());
        assertTrue(updated.getQuotaJson() != null && updated.getQuotaJson().contains("1000"));

        assertThrows(BizException.class, () ->
                tenantService.create(new TenantCreateCmd(code, null, "重复", null, null, null)));

        Integer audits = jdbc.queryForObject(
                "SELECT count(*) FROM audit_log WHERE resource='tenant'", Integer.class);
        assertTrue(audits != null && audits >= 2);
    }
}
