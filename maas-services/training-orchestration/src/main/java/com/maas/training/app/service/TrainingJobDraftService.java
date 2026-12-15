/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.audit.AuditUser;
import com.maas.training.domain.repository.TrainingJobDraftRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 训练创建向导草稿服务（服务端，跨端同步）。
 *
 * <p>分层：app。所有者取 {@link AuditUser} 当前用户；缺失时以租户占位，保证可用。</p>
 */
@Service
public class TrainingJobDraftService {

    private final TrainingJobDraftRepository repository;
    private final ObjectMapper objectMapper;

    public TrainingJobDraftService(TrainingJobDraftRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    /** 当前用户草稿（无则返回 null payload）。 */
    public DraftView current() {
        String owner = owner();
        return repository.findByOwner(owner)
                .map(d -> new DraftView(parse(d.payload()), d.updatedAt()))
                .orElseGet(() -> new DraftView(null, null));
    }

    /** 保存/覆盖当前用户草稿。 */
    @Transactional
    public void save(JsonNode payload) {
        repository.save(owner(), payload == null ? "{}" : payload.toString());
    }

    /** 删除当前用户草稿。 */
    @Transactional
    public void clear() {
        repository.deleteByOwner(owner());
    }

    private JsonNode parse(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    private String owner() {
        String user = AuditUser.current();
        if (user != null && !user.isBlank()) {
            return user;
        }
        return "tenant-" + com.maas.common.core.tenant.TenantContext.getTenantId();
    }

    /**
     * 草稿视图。
     *
     * @param payload   向导表单 JSON（可为 null）
     * @param updatedAt 更新时间（可为 null）
     */
    public record DraftView(JsonNode payload, java.time.OffsetDateTime updatedAt) {
    }
}
