/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.repository;

import com.maas.serving.domain.entity.InferenceRoute;

import java.util.List;
import java.util.Optional;

/**
 * 推理路由仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 实现。</p>
 */
public interface InferenceRouteRepository {

    /** 新增路由并回填 ID。 */
    InferenceRoute save(InferenceRoute route);

    /** 更新权重/状态。 */
    InferenceRoute update(InferenceRoute route);

    /** 按租户查询。 */
    Optional<InferenceRoute> findById(Long tenantId, Long id);

    /** 租户路由列表。 */
    List<InferenceRoute> list(Long tenantId);

    /** 扫描待自动回滚的活跃路由（跨租户）。 */
    List<InferenceRoute> listActiveForRollback();
}
