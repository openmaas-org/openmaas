/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.repository;

import com.maas.pipeline.domain.entity.PipelinePreflightSnapshot;

import java.util.Optional;

/**
 * 预检快照仓储。
 *
 * <p>分层：domain。</p>
 */
public interface PipelinePreflightRepository {

    /** 保存快照。 */
    PipelinePreflightSnapshot save(PipelinePreflightSnapshot snapshot);

    /** 按 ID 查询。 */
    Optional<PipelinePreflightSnapshot> findById(Long id);
}
