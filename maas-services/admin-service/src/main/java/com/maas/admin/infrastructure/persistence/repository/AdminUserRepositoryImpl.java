/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.admin.domain.entity.AdminUser;
import com.maas.admin.domain.repository.AdminUserRepository;
import com.maas.admin.infrastructure.persistence.converter.AdminUserConverter;
import com.maas.admin.infrastructure.persistence.mapper.AdminUserMapper;
import com.maas.admin.infrastructure.persistence.po.AdminUserPO;
import com.maas.common.core.result.PageResult;
import com.maas.common.mybatis.SearchText;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 用户仓储实现（MyBatis-Plus + JdbcTemplate 处理 user_role）。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class AdminUserRepositoryImpl implements AdminUserRepository {

    private final AdminUserMapper mapper;
    private final JdbcTemplate jdbc;

    public AdminUserRepositoryImpl(AdminUserMapper mapper, JdbcTemplate jdbc) {
        this.mapper = mapper;
        this.jdbc = jdbc;
    }

    @Override
    public Optional<AdminUser> findByUsername(long tenantId, String username) {
        AdminUserPO po = mapper.selectOne(new LambdaQueryWrapper<AdminUserPO>()
                .eq(AdminUserPO::getTenantId, tenantId)
                .eq(AdminUserPO::getUsername, username)
                .last("LIMIT 1"));
        return Optional.ofNullable(AdminUserConverter.toDomain(po));
    }

    @Override
    public Optional<AdminUser> findById(Long id) {
        return Optional.ofNullable(AdminUserConverter.toDomain(mapper.selectById(id)));
    }

    @Override
    public AdminUser save(AdminUser user) {
        AdminUserPO po = AdminUserConverter.toPo(user);
        mapper.insert(po);
        user.setId(po.getId());
        return user;
    }

    @Override
    public void update(AdminUser user) {
        mapper.updateById(AdminUserConverter.toPo(user));
    }

    @Override
    public PageResult<AdminUser> page(Long tenantId, String keyword, long page, long size) {
        LambdaQueryWrapper<AdminUserPO> wrapper = new LambdaQueryWrapper<AdminUserPO>()
                .eq(tenantId != null, AdminUserPO::getTenantId, tenantId)
                .apply(SearchText.contains(keyword) != null, "username ILIKE {0}", SearchText.contains(keyword))
                .orderByDesc(AdminUserPO::getCreatedAt);
        Page<AdminUserPO> result = mapper.selectPage(new Page<>(page, size), wrapper);
        List<AdminUser> records = result.getRecords().stream()
                .map(AdminUserConverter::toDomain).toList();
        return PageResult.of(page, size, result.getTotal(), records);
    }

    @Override
    public void softDelete(Long id) {
        mapper.deleteById(id);
    }

    @Override
    public long countActivePlatformAdmins() {
        return mapper.selectCount(new LambdaQueryWrapper<AdminUserPO>()
                .eq(AdminUserPO::getIsPlatformAdmin, true)
                .eq(AdminUserPO::getStatus, AdminUser.STATUS_ACTIVE));
    }

    @Override
    public List<String> replaceRoles(Long userId, long tenantId, List<String> roleCodes) {
        jdbc.update("DELETE FROM user_role WHERE user_id=?", userId);
        if (roleCodes == null || roleCodes.isEmpty()) {
            return List.of();
        }
        List<String> unresolved = new ArrayList<>();
        for (String code : roleCodes) {
            // 优先本租户自定义角色，其次系统内置（tenant_id=0）
            List<Long> roleIds = jdbc.queryForList(
                    "SELECT id FROM role WHERE deleted=0 AND tenant_id=? AND code=?",
                    Long.class, tenantId, code);
            if (roleIds.isEmpty() && tenantId != 0L) {
                roleIds = jdbc.queryForList(
                        "SELECT id FROM role WHERE deleted=0 AND tenant_id=0 AND code=?",
                        Long.class, code);
            }
            if (roleIds.isEmpty()) {
                unresolved.add(code);
            } else {
                jdbc.update("INSERT INTO user_role (user_id, role_id) VALUES (?, ?)",
                        userId, roleIds.get(0));
            }
        }
        return unresolved;
    }

    @Override
    public List<String> roleCodes(Long userId) {
        return jdbc.queryForList("SELECT r.code FROM user_role ur JOIN role r ON r.id=ur.role_id"
                + " WHERE ur.user_id=? ORDER BY r.code", String.class, userId);
    }
}
