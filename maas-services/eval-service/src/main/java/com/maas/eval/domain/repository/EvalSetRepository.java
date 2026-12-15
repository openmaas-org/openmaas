/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.domain.repository;

import com.maas.common.core.result.PageResult;
import com.maas.eval.domain.entity.EvalSet;

import java.util.Optional;

/** 金标集仓储端口。 */
public interface EvalSetRepository {

    /** 按 ID 查询。 */
    Optional<EvalSet> findById(Long id);

    /** 按 code+version 查询。 */
    Optional<EvalSet> findByCodeAndVersion(String code, Integer version);

    /** 新增。 */
    EvalSet save(EvalSet evalSet);

    /** 分页。 */
    PageResult<EvalSet> page(String keyword, long page, long size);

    /** 软删除。 */
    void softDelete(Long id);
}
