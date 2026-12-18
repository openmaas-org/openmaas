/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.repository;

import com.maas.serving.domain.entity.InferenceApiKey;

import java.util.List;
import java.util.Optional;

/**
 * 租户级推理 API Key 仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 实现。</p>
 */
public interface InferenceApiKeyRepository {

    /** 新增并返回。 */
    InferenceApiKey save(InferenceApiKey key);

    /** 更新。 */
    void update(InferenceApiKey key);

    /** 按租户与 ID 查询。 */
    Optional<InferenceApiKey> findById(Long tenantId, Long id);

    /** 按哈希跨租户查询（全局唯一）。 */
    Optional<InferenceApiKey> findByHash(String keyHash);

    /** 租户 Key 列表。 */
    List<InferenceApiKey> list(Long tenantId);
}
