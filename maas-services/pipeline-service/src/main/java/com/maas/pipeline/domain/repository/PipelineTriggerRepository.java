/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.repository;

import com.maas.pipeline.domain.entity.PipelineTrigger;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 流水线触发器仓储。
 *
 * <p>分层：domain。</p>
 */
public interface PipelineTriggerRepository {

    /** 保存。 */
    PipelineTrigger save(PipelineTrigger trigger);

    /** 当前租户列表。 */
    List<PipelineTrigger> list(long tenantId);

    /** 按 ID 查询。 */
    Optional<PipelineTrigger> find(Long id, long tenantId);

    /** 按 Webhook 令牌查询。 */
    Optional<PipelineTrigger> findByToken(String token);

    /** 到期触发器（跨租户）。 */
    List<PipelineTrigger> findDue(OffsetDateTime now, int limit);

    /** 条件推进下一次触发时间；成功返回 true。 */
    boolean markFired(long id, OffsetDateTime expected, OffsetDateTime next, OffsetDateTime now);

    /** 删除。 */
    void delete(long id, long tenantId);
}
