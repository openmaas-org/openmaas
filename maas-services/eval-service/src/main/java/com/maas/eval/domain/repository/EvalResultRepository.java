/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.domain.repository;

import com.maas.eval.domain.entity.EvalResult;

/** 评测结果仓储端口。 */
public interface EvalResultRepository {

    /** 新增结果。 */
    EvalResult save(EvalResult result);
}
