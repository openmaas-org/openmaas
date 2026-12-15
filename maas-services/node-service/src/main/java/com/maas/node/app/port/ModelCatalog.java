/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.port;

import com.maas.node.app.support.MemoryEstimator;

/**
 * 模型元数据目录（供资源估算使用）。
 *
 * <p>分层：app/port，infrastructure 直连 base-model-service 实现（ADR-0003）。</p>
 */
public interface ModelCatalog {

    /**
     * 查询基座模型估算元数据。
     *
     * @param modelId  基座模型 ID
     * @param tenantId 租户 ID（透传 X-Tenant-Id）
     * @return 模型元数据
     */
    MemoryEstimator.ModelMeta meta(long modelId, long tenantId);
}
