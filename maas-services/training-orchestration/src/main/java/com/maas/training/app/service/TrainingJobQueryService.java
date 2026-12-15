/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.training.app.dto.TrainingJobPageQuery;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.domain.vo.TrainingJobQuery;
import org.springframework.stereotype.Service;

/**
 * 训练任务读服务（app 层）。
 *
 * <p>分层：app。</p>
 */
@Service
public class TrainingJobQueryService {

    private final TrainingJobRepository jobRepository;

    public TrainingJobQueryService(TrainingJobRepository jobRepository) {
        this.jobRepository = jobRepository;
    }

    /**
     * 分页查询训练任务。
     *
     * @param query 查询条件
     * @return 分页结果
     */
    public PageResult<TrainingJob> page(TrainingJobPageQuery query) {
        TrainingJobQuery domainQuery = new TrainingJobQuery(query.keyword(), query.method(), query.status());
        return jobRepository.page(domainQuery, query.page(), query.size());
    }

    /**
     * 查询任务详情。
     *
     * @param id 任务 ID
     * @return 任务
     * @throws BizException 不存在返回 40400
     */
    public TrainingJob detail(Long id) {
        return jobRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.TRAINING_JOB_NOT_FOUND, "训练任务不存在"));
    }
}
