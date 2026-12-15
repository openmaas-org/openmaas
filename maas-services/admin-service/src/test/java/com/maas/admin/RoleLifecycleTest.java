/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin;

import com.maas.admin.app.service.RoleService;
import com.maas.admin.domain.entity.Role;
import com.maas.admin.domain.vo.RoleCodes;
import com.maas.common.core.exception.BizException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 角色/权限生命周期集成测试（P3 前置）。
 */
@SpringBootTest
@Testcontainers
class RoleLifecycleTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_role").withUsername("maas").withPassword("maas");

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
    private RoleService roleService;

    @Autowired
    private com.maas.admin.app.service.SystemSettingService settingService;

    @Test
    @DisplayName("生效权限：开关 + 角色权限 JSON")
    void effectivePermissions() {
        // 默认关闭
        Map<String, Object> off = roleService.effectivePermissions(0L, RoleCodes.OBSERVER);
        assertEquals(false, off.get("enabled"));
        settingService.update(0L, Map.of("security.permission_enabled", "true"));
        Map<String, Object> on = roleService.effectivePermissions(0L, RoleCodes.OBSERVER);
        assertEquals(true, on.get("enabled"));
        assertTrue(String.valueOf(on.get("permissions")).contains("assistant"));
        // 恢复
        settingService.update(0L, Map.of("security.permission_enabled", "false"));
    }

    @Test
    @DisplayName("权限目录 + 自定义角色 CRUD + 内置不可删")
    void roleLifecycle() {
        assertTrue(roleService.catalog().containsKey("assistant"));
        assertTrue(roleService.catalog().get("assistant").contains("call"));

        Role custom = roleService.create(5L, "analyst", "分析师", "只读分析",
                "{\"gpu\":[\"read\"],\"assistant\":[\"call\"]}");
        assertEquals("ANALYST", custom.getCode());
        assertFalse(custom.getIsSystem());
        assertTrue(roleService.list(5L).stream().anyMatch(r -> "ANALYST".equals(r.getCode())));
        // 内置角色对租户可见
        assertTrue(roleService.list(5L).stream().anyMatch(r -> RoleCodes.OBSERVER.equals(r.getCode())));

        Role updated = roleService.update(custom.getId(), "分析师2", "描述2",
                "{\"gpu\":[\"read\",\"release\"]}");
        assertEquals("分析师2", updated.getName());
        assertTrue(updated.getPermissions().contains("release"));

        assertEquals("描述2", roleService.detail(custom.getId()).getDescription());
        roleService.delete(custom.getId());
        assertFalse(roleService.list(5L).stream().anyMatch(r -> "ANALYST".equals(r.getCode())));

        Long builtinId = roleService.list(0L).stream()
                .filter(r -> RoleCodes.OBSERVER.equals(r.getCode())).findFirst().orElseThrow().getId();
        assertThrows(BizException.class, () -> roleService.delete(builtinId));
    }
}
