/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin;

import com.maas.admin.app.dto.UserCreateCmd;
import com.maas.admin.app.dto.VerifyResult;
import com.maas.admin.app.dto.TenantCreateCmd;
import com.maas.admin.app.service.RoleService;
import com.maas.admin.app.service.TenantService;
import com.maas.admin.app.service.UserService;
import com.maas.admin.domain.entity.AdminUser;
import com.maas.admin.domain.vo.RoleCodes;
import com.maas.common.core.exception.BizException;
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

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 用户/角色/登录校验/审计集成测试。
 */
@SpringBootTest
@Testcontainers
class UserRoleIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_admin").withUsername("maas").withPassword("maas");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        String url = POSTGRES.getJdbcUrl();
        registry.add("spring.datasource.url", () ->
                url.contains("?") ? url + "&stringtype=unspecified&currentSchema=admin"
                        : url + "?stringtype=unspecified&currentSchema=admin");
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("maas.admin.initial-password", () -> "Admin@12345");
    }

    @Autowired
    private UserService userService;

    @Autowired
    private RoleService roleService;

    @Autowired
    private TenantService tenantService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("初始 admin 播种 + 内置角色")
    void seededAdminAndRoles() {
        VerifyResult admin = userService.verify(0L, "admin", "Admin@12345");
        assertNotNull(admin);
        assertEquals(RoleCodes.PLATFORM_ADMIN, admin.role());
        assertTrue(roleService.list(0L).stream().anyMatch(r -> RoleCodes.TENANT_ADMIN.equals(r.getCode())));
    }

    @Test
    @DisplayName("创建用户 + 密码校验 + 角色 + 审计 + 登录名唯一")
    void createVerifyAudit() {
        AdminUser user = userService.create(new UserCreateCmd(0L, "tester-" + System.nanoTime(),
                "测试用户", "t@test.io", "备注", "secret123", List.of(RoleCodes.OBSERVER), false));
        assertTrue(user.getMustChangePassword());

        VerifyResult ok = userService.verify(0L, user.getUsername(), "secret123");
        assertNotNull(ok);
        assertEquals(RoleCodes.OBSERVER, ok.role());
        assertNull(userService.verify(0L, user.getUsername(), "wrong-pass"));

        Integer audits = jdbc.queryForObject(
                "SELECT count(*) FROM audit_log WHERE resource='user' AND action='create'",
                Integer.class);
        assertTrue(audits != null && audits >= 1);
        Integer loginAudits = jdbc.queryForObject(
                "SELECT count(*) FROM audit_log WHERE resource='auth' AND action='login'",
                Integer.class);
        assertTrue(loginAudits != null && loginAudits >= 1);
        Integer failedLogins = jdbc.queryForObject(
                "SELECT count(*) FROM audit_log WHERE resource='auth' AND action='login-failed'",
                Integer.class);
        assertTrue(failedLogins != null && failedLogins >= 1);

        assertThrows(BizException.class, () -> userService.create(new UserCreateCmd(0L,
                user.getUsername(), "重复", null, null, "secret123", List.of(RoleCodes.OBSERVER),
                false)));

        // 邮箱/描述独立更新（回归：曾因大括号错位导致只改邮箱不生效）
        userService.update(user.getId(), new com.maas.admin.app.dto.UserUpdateCmd(
                null, "new@test.io", "新备注", null, null));
        AdminUser updated = userService.detail(user.getId());
        assertEquals("new@test.io", updated.getEmail());
        assertEquals("新备注", updated.getDescription());
        assertEquals("测试用户", updated.getDisplayName());
    }

    @Test
    @DisplayName("多租户角色分配：自定义优先/内置回退/默认角色/非法码 400")
    void tenantAwareRoleAssignment() {
        long tenantId = 5L;
        roleService.create(tenantId, "ANALYST", "分析师", "只读分析", "{\"training\":[\"read\"]}");

        AdminUser custom = userService.create(new UserCreateCmd(tenantId,
                "analyst-" + System.nanoTime(), "分析师用户", null, null, "secret123",
                List.of("ANALYST"), false));
        assertTrue(custom.getRoles().contains("ANALYST"));

        // 内置角色回退（跨租户可分配）
        AdminUser builtin = userService.create(new UserCreateCmd(tenantId,
                "obs-" + System.nanoTime(), "观察者", null, null, "secret123",
                List.of(RoleCodes.OBSERVER), false));
        assertTrue(builtin.getRoles().contains(RoleCodes.OBSERVER));

        // 未选角色 → 套用租户默认角色
        var tenant = tenantService.create(new TenantCreateCmd("t-def-" + System.nanoTime(), null,
                "默认角色租户", null, null, RoleCodes.TRAINER));
        AdminUser byDefault = userService.create(new UserCreateCmd(tenant.getId(),
                "def-" + System.nanoTime(), "默认角色用户", null, null, "secret123", null, false));
        assertTrue(byDefault.getRoles().contains(RoleCodes.TRAINER));

        // 非法角色码 → 400 且不创建用户
        int before = jdbc.queryForObject("SELECT count(*) FROM sys_user", Integer.class);
        assertThrows(BizException.class, () -> userService.create(new UserCreateCmd(tenantId,
                "bad-" + System.nanoTime(), "非法", null, null, "secret123",
                List.of("NO_SUCH_ROLE"), false)));
        int after = jdbc.queryForObject("SELECT count(*) FROM sys_user", Integer.class);
        assertEquals(before, after);
    }
}
