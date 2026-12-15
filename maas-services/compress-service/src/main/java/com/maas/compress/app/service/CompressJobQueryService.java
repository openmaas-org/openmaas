/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.compress.app.dto.CompressJobPageQuery;
import com.maas.compress.domain.entity.CompressionJob;
import com.maas.compress.domain.repository.CompressionJobRepository;
import org.springframework.stereotype.Service;

/**
 * 压缩任务读服务（app 层）。
 *
 * <p>分层：app。</p>
 */
@Service
public class CompressJobQueryService {

    private final CompressionJobRepository jobRepository;

    public CompressJobQueryService(CompressionJobRepository jobRepository) {
        this.jobRepository = jobRepository;
    }

    /**
     * 分页查询压缩任务。
     *
     * @param query 查询条件
     * @return 分页结果
     */
    public PageResult<CompressionJob> page(CompressJobPageQuery query) {
        return jobRepository.page(query.keyword(), query.method(), query.status(),
                query.createdFrom(), query.createdTo(), query.page(), query.size());
    }

    /**
     * 查询任务详情。
     *
     * @param id 任务 ID
     * @return 任务
     * @throws BizException 不存在返回 40400
     */
    public CompressionJob detail(Long id) {
        return jobRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.COMPRESS_JOB_NOT_FOUND, "压缩任务不存在"));
    }
}
