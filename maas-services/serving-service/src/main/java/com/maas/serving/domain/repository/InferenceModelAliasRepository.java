/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.repository;

import com.maas.serving.domain.entity.InferenceModelAlias;

import java.util.List;
import java.util.Optional;

/**
 * 逻辑模型别名仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 实现。</p>
 */
public interface InferenceModelAliasRepository {

    /** 新增并返回。 */
    InferenceModelAlias save(InferenceModelAlias alias);

    /** 更新。 */
    void update(InferenceModelAlias alias);

    /** 按租户与 ID 查询。 */
    Optional<InferenceModelAlias> findById(Long tenantId, Long id);

    /** 按租户与别名查询。 */
    Optional<InferenceModelAlias> findByAlias(Long tenantId, String alias);

    /** 租户别名列表。 */
    List<InferenceModelAlias> list(Long tenantId);

    /** 删除。 */
    void delete(Long tenantId, Long id);
}
