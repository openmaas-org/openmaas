/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.domain.repository;

import com.maas.training.domain.entity.PipelineRunArchive;

import java.util.List;
import java.util.Optional;

/**
 * 流水线运行归档仓储。
 *
 * <p>分层：domain。</p>
 */
public interface PipelineRunArchiveRepository {

    /** 幂等写入（同租户同 runId 覆盖）。 */
    void upsert(Long tenantId, PipelineRunArchive archive);

    /** 最近归档。 */
    List<PipelineRunArchive> list(int limit);

    /** 按 runId 查询。 */
    Optional<PipelineRunArchive> find(String runId);
}
