/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.repository;

import com.maas.serving.domain.vo.InferenceEndpointVersion;

import java.util.List;

/**
 * 推理端点版本历史仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 实现。</p>
 */
public interface InferenceVersionRepository {

    /**
     * 新增版本记录并回填 ID。
     *
     * @param version 版本记录
     * @return 持久化后的记录
     */
    InferenceEndpointVersion save(InferenceEndpointVersion version);

    /**
     * 查询端点版本历史（时间倒序）。
     *
     * @param endpointId 端点 ID
     * @return 版本列表
     */
    List<InferenceEndpointVersion> findByEndpointId(Long endpointId);
}
