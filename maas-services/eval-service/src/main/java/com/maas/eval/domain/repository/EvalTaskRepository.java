/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.domain.repository;

import com.maas.common.core.result.PageResult;
import com.maas.eval.domain.entity.EvalTask;
import com.maas.eval.domain.vo.EvalStatus;

import java.util.Optional;

/** 评测任务仓储端口。 */
public interface EvalTaskRepository {

    /** 按 ID 查询。 */
    Optional<EvalTask> findById(Long id);

    /** 新增。 */
    EvalTask save(EvalTask task);

    /** 更新。 */
    void update(EvalTask task);

    /** 分页。 */
    PageResult<EvalTask> page(String keyword, EvalStatus status, long page, long size);
}
