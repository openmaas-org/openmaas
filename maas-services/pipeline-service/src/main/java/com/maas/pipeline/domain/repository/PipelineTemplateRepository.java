/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.repository;

import com.maas.pipeline.domain.entity.PipelineTemplate;

import java.util.List;
import java.util.Optional;

/**
 * 流水线模板仓储。
 *
 * <p>分层：domain。</p>
 */
public interface PipelineTemplateRepository {

    /** 保存。 */
    PipelineTemplate save(PipelineTemplate template);

    /** 更新。 */
    void update(PipelineTemplate template);

    /** 按名称查询。 */
    Optional<PipelineTemplate> findByName(String name);

    /** 按 ID 查询（忽略租户，用于 GLOBAL 共享）。 */
    Optional<PipelineTemplate> findAnyById(Long id);

    /** 查询当前租户/用户可见模板（含 GLOBAL）。 */
    List<PipelineTemplate> listVisible(Long tenantId, Long userId, String keyword, int limit);

    /** 平台管理员查询租户内全部模板（含 PRIVATE）。 */
    List<PipelineTemplate> listVisibleForAdmin(Long tenantId, String keyword, int limit);

    /** 删除。 */
    void delete(Long id);
}
