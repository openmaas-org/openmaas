/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin;

import com.maas.admin.app.service.TenantService;
import com.maas.admin.app.service.UserService;
import com.maas.admin.domain.entity.AdminUser;
import com.maas.admin.domain.entity.Tenant;
import com.maas.common.core.exception.BizException;
import com.maas.common.web.security.UserContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 生命周期与保护规则测试：租户禁用拦截登录、自助改密、最后一个平台管理员/自身保护。
 */
@SpringBootTest
@Testcontainers
class AdminLifecycleTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_lifecycle").withUsername("maas").withPassword("maas");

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
    private UserService userService;

    @Autowired
    private TenantService tenantService;

    @Test
    @DisplayName("禁用租户后其用户不可登录（恢复后可登录）")
    void tenantDisabledBlocksLogin() {
        // 默认租户禁止停用
        assertThrows(BizException.class, () -> tenantService.setStatus(0L, Tenant.STATUS_DISABLED));

        String code = "t-" + System.nanoTime();
        Tenant tenant = tenantService.create(new com.maas.admin.app.dto.TenantCreateCmd(
                code, null, "禁用测试租户", null, null, null));
        String username = "tu-" + System.nanoTime();
        userService.create(new com.maas.admin.app.dto.UserCreateCmd(tenant.getId(), username,
                "租户用户", null, null, "pass1234", java.util.List.of("OBSERVER"), false));
        assertNotNull(userService.verify(tenant.getId(), username, "pass1234"));
        tenantService.setStatus(tenant.getId(), Tenant.STATUS_DISABLED);
        assertNull(userService.verify(tenant.getId(), username, "pass1234"));
        tenantService.setStatus(tenant.getId(), Tenant.STATUS_ACTIVE);
        assertNotNull(userService.verify(tenant.getId(), username, "pass1234"));
    }

    @Test
    @DisplayName("自助改密：旧密码校验 + 清除强制改密")
    void changePasswordFlow() {
        String username = "cp-" + System.nanoTime();
        AdminUser user = userService.create(new com.maas.admin.app.dto.UserCreateCmd(0L, username,
                "改密用户", null, null, "oldpass1", java.util.List.of("OBSERVER"), false));
        assertNotNull(userService.verify(0L, username, "oldpass1"));
        userService.changePassword(username, "oldpass1", "newpass2");
        assertNull(userService.verify(0L, username, "oldpass1"));
        assertNotNull(userService.verify(0L, username, "newpass2"));
        assertThrows(BizException.class,
                () -> userService.changePassword(username, "wrong", "another1"));
    }


    @Test
    @DisplayName("多租户登录：租户编码/域名解析 + 停用拒绝")
    void tenantCodeAndDomainLogin() {
        String code = "login-" + System.nanoTime();
        String domain = "t" + System.nanoTime() + ".example.com";
        Tenant tenant = tenantService.create(new com.maas.admin.app.dto.TenantCreateCmd(
                code, domain, "登录租户", null, null, null));
        String username = "login-user-" + System.nanoTime();
        userService.create(new com.maas.admin.app.dto.UserCreateCmd(tenant.getId(), username,
                "登录用户", null, null, "pass1234", java.util.List.of("OBSERVER"), false));

        assertNotNull(userService.verify(0L, code, null, username, "pass1234"));
        assertNotNull(userService.verify(0L, null, domain, username, "pass1234"));
        assertNull(userService.verify(0L, null, "unknown.example.com", username, "pass1234"));

        tenantService.setStatus(tenant.getId(), Tenant.STATUS_DISABLED);
        assertNull(userService.verify(0L, code, null, username, "pass1234"));
    }
    @Test
    @DisplayName("保护：不可删除自身 / 最后一个平台管理员")
    void protections() {
        AdminUser admin = userService.page(0L, "admin", 1, 10).records().stream()
                .filter(AdminUser::getIsPlatformAdmin).findFirst().orElseThrow();

        UserContext.set(new UserContext("admin", "admin", UserContext.ROLE_PLATFORM_ADMIN, 0L));
        assertThrows(BizException.class, () -> userService.delete(admin.getId()));
        assertThrows(BizException.class, () -> userService.setStatus(admin.getId(), "disabled"));

        UserContext.set(new UserContext("someone", "someone", UserContext.ROLE_PLATFORM_ADMIN, 0L));
        assertThrows(BizException.class, () -> userService.delete(admin.getId()));
        UserContext.clear();
    }
}
