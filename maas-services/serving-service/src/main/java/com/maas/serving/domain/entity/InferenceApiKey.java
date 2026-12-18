/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.entity;

import java.time.OffsetDateTime;

/**
 * 租户级推理 API Key 聚合。
 *
 * <p>分层：domain。仅保存哈希；明文只在创建/轮换时返回一次。</p>
 */
public class InferenceApiKey {

    private Long id;

    /** 所属租户。 */
    private Long tenantId;

    /** Key 名称/用途。 */
    private String name;

    /** SHA-256 hex。 */
    private String keyHash;

    /** 展示前缀。 */
    private String keyPrefix;

    /** 允许访问的逻辑模型别名 JSON；空=全部。 */
    private String allowedModelsJson;

    /** 过期时间；可空。 */
    private OffsetDateTime expiresAt;

    /** 撤销时间；非空=已撤销。 */
    private OffsetDateTime revokedAt;

    private String createdBy;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    /** 是否已撤销。 */
    public boolean isRevoked() {
        return revokedAt != null;
    }

    /** 是否在有效期内。 */
    public boolean isExpired(OffsetDateTime now) {
        return expiresAt != null && !expiresAt.isAfter(now);
    }

    /** 写入新 Key 的哈希与前缀。 */
    public void issue(String hash, String prefix) {
        this.keyHash = hash;
        this.keyPrefix = prefix;
        this.revokedAt = null;
        this.updatedAt = OffsetDateTime.now();
    }

    /** 撤销 Key。 */
    public void revoke() {
        this.revokedAt = OffsetDateTime.now();
        this.updatedAt = OffsetDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getTenantId() {
        return tenantId;
    }

    public void setTenantId(Long tenantId) {
        this.tenantId = tenantId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getKeyHash() {
        return keyHash;
    }

    public void setKeyHash(String keyHash) {
        this.keyHash = keyHash;
    }

    public String getKeyPrefix() {
        return keyPrefix;
    }

    public void setKeyPrefix(String keyPrefix) {
        this.keyPrefix = keyPrefix;
    }

    public String getAllowedModelsJson() {
        return allowedModelsJson;
    }

    public void setAllowedModelsJson(String allowedModelsJson) {
        this.allowedModelsJson = allowedModelsJson;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(OffsetDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public OffsetDateTime getRevokedAt() {
        return revokedAt;
    }

    public void setRevokedAt(OffsetDateTime revokedAt) {
        this.revokedAt = revokedAt;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(String createdBy) {
        this.createdBy = createdBy;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
