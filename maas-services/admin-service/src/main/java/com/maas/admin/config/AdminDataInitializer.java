/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.config;

import com.maas.admin.app.dto.UserCreateCmd;
import com.maas.admin.app.service.UserService;
import com.maas.admin.domain.entity.Role;
import com.maas.admin.domain.repository.AdminUserRepository;
import com.maas.admin.domain.repository.RoleRepository;
import com.maas.admin.app.support.PermissionPresets;
import com.maas.admin.domain.vo.RoleCodes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 初始数据播种：默认租户、内置角色、初始 admin（平台管理员）。
 *
 * <p>分层：bootstrap/config。仅在缺失时创建，幂等。</p>
 */
@Component
public class AdminDataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminDataInitializer.class);

    private final JdbcTemplate jdbc;
    private final UserService userService;
    private final AdminUserRepository userRepository;
    private final RoleRepository roleRepository;
    private final String initialPassword;

    public AdminDataInitializer(JdbcTemplate jdbc, UserService userService,
                                AdminUserRepository userRepository, RoleRepository roleRepository,
                                @Value("${maas.admin.initial-password:}") String initialPassword) {
        this.jdbc = jdbc;
        this.userService = userService;
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.initialPassword = initialPassword;
    }

    @Override
    public void run(String... args) {
        seedTenant();
        seedRoles();
        seedAdmin();
    }

    private void seedTenant() {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM tenant WHERE id=0", Integer.class);
        if (count != null && count == 0) {
            jdbc.update("INSERT INTO tenant (id, code, name, status, created_at, updated_at, version)"
                    + " VALUES (0, 'default', '默认租户', 'active', now(), now(), 0)");
            log.info("[ADMIN] seeded default tenant");
        }
    }

    private void seedRoles() {
        for (String code : RoleCodes.ALL) {
            if (roleRepository.findByCode(0L, code).isEmpty()) {
                Role role = new Role();
                role.setTenantId(0L);
                role.setCode(code);
                role.setName(code);
                role.setIsSystem(true);
                role.setPermissions(PermissionPresets.get(code));
                roleRepository.save(role);
            }
        }
    }

    private void seedAdmin() {
        if (userRepository.findByUsername(0L, "admin").isPresent()) {
            return;
        }
        if (initialPassword == null || initialPassword.isBlank()) {
            throw new IllegalStateException(
                    "ADMIN_INITIAL_PASSWORD 未设置：首次启动必须提供至少 8 位初始密码");
        }
        if (initialPassword.length() < 8 || "admin".equalsIgnoreCase(initialPassword)) {
            throw new IllegalStateException(
                    "ADMIN_INITIAL_PASSWORD 过弱：至少 8 位且不得为 admin");
        }
        userService.create(new UserCreateCmd(0L, "admin", "平台管理员", null, null, initialPassword,
                List.of(RoleCodes.PLATFORM_ADMIN), true));
        log.info("[ADMIN] seeded platform admin (username=admin)");
    }
}
