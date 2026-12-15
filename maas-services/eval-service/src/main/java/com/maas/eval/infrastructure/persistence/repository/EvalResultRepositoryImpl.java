/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.infrastructure.persistence.repository;

import com.maas.eval.domain.entity.EvalResult;
import com.maas.eval.domain.repository.EvalResultRepository;
import com.maas.eval.infrastructure.persistence.converter.EvalResultConverter;
import com.maas.eval.infrastructure.persistence.mapper.EvalResultMapper;
import org.springframework.stereotype.Repository;

/** 评测结果仓储实现。 */
@Repository
public class EvalResultRepositoryImpl implements EvalResultRepository {

    private final EvalResultMapper mapper;

    public EvalResultRepositoryImpl(EvalResultMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public EvalResult save(EvalResult result) {
        mapper.insert(EvalResultConverter.toPO(result));
        return result;
    }
}
