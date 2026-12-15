/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.serving.app.dto.InferencePageQuery;
import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.domain.vo.InferenceQuery;
import org.springframework.stereotype.Service;

/**
 * 推理实例读服务（app 层）。
 *
 * <p>分层：app。</p>
 */
@Service
public class InferenceQueryService {

    private final InferenceInstanceRepository instanceRepository;

    public InferenceQueryService(InferenceInstanceRepository instanceRepository) {
        this.instanceRepository = instanceRepository;
    }

    /** 分页查询。 */
    public PageResult<InferenceInstance> page(InferencePageQuery query) {
        InferenceQuery domainQuery = new InferenceQuery(query.keyword(), query.engine(), query.status());
        return instanceRepository.page(domainQuery, query.page(), query.size());
    }

    /** 详情。 */
    /** 按名称查询最近实例（Runner 幂等）。 */
    public java.util.Optional<InferenceInstance> findByName(String name) {
        return instanceRepository.findByName(name);
    }

    public InferenceInstance detail(Long id) {
        return instanceRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.INFERENCE_ENDPOINT_NOT_FOUND, "推理实例不存在"));
    }
}
