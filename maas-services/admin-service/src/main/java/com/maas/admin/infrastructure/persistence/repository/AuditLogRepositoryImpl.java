/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.infrastructure.persistence.repository;

import com.maas.admin.domain.entity.AuditLog;
import com.maas.admin.domain.repository.AuditLogRepository;
import com.maas.admin.infrastructure.persistence.converter.AuditLogConverter;
import com.maas.admin.infrastructure.persistence.mapper.AuditLogMapper;
import com.maas.admin.infrastructure.persistence.po.AuditLogPO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.common.core.result.PageResult;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 审计日志仓储实现（MyBatis-Plus）。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class AuditLogRepositoryImpl implements AuditLogRepository {

    private final AuditLogMapper mapper;

    public AuditLogRepositoryImpl(AuditLogMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public AuditLog save(AuditLog log) {
        AuditLogPO po = AuditLogConverter.toPo(log);
        mapper.insert(po);
        log.setId(po.getId());
        return log;
    }

    @Override
    public PageResult<AuditLog> page(long tenantId, String action, String resource,
                                     long page, long size) {
        LambdaQueryWrapper<AuditLogPO> wrapper = new LambdaQueryWrapper<AuditLogPO>()
                .eq(AuditLogPO::getTenantId, tenantId)
                .eq(action != null && !action.isBlank(), AuditLogPO::getAction, action)
                .eq(resource != null && !resource.isBlank(), AuditLogPO::getResource, resource)
                .orderByDesc(AuditLogPO::getCreatedAt);
        Page<AuditLogPO> result = mapper.selectPage(new Page<>(page, size), wrapper);
        List<AuditLog> records = result.getRecords().stream()
                .map(AuditLogConverter::toDomain).toList();
        return PageResult.of(page, size, result.getTotal(), records);
    }
}
