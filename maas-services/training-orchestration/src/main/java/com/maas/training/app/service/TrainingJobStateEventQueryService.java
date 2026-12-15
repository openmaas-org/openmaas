/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.maas.training.adapter.web.dto.TrainingJobStateEventResponse;
import com.maas.training.domain.repository.TrainingJobStateEventRepository;
import org.springframework.stereotype.Service;

import com.maas.common.core.result.PageResult;

import java.util.List;

/** 训练任务状态事件查询（ADR-0009 P5）。分层：app/service。 */
@Service
public class TrainingJobStateEventQueryService {

    private static final int DEFAULT_LIMIT = 200;

    private final TrainingJobStateEventRepository eventRepository;
    private final TrainingJobQueryService queryService;

    public TrainingJobStateEventQueryService(TrainingJobStateEventRepository eventRepository,
                                             TrainingJobQueryService queryService) {
        this.eventRepository = eventRepository;
        this.queryService = queryService;
    }

    /**
     * 查询任务状态事件。
     *
     * @param id    任务 ID
     * @param limit 条数上限（可空）
     * @return 事件列表
     */
    /**
     * 分页查询状态事件。
     *
     * @param id   任务 ID
     * @param page 页码
     * @param size 每页
     * @return 分页结果
     */
    public PageResult<TrainingJobStateEventResponse> page(Long id, long page, long size) {
        queryService.detail(id);
        PageResult<com.maas.training.domain.vo.TrainingJobStateEvent> result = eventRepository.pageByJob(id, page, size);
        return PageResult.of(result.page(), result.size(), result.total(), result.records().stream()
                .map(e -> new TrainingJobStateEventResponse(e.id(), e.jobId(), e.fromState(), e.toState(),
                        e.reason(), e.actor(), e.attempt(), e.createdAt()))
                .toList());
    }

    public List<TrainingJobStateEventResponse> list(Long id, Integer limit) {
        queryService.detail(id);   // 校验存在（不存在抛 40400）
        int size = limit == null || limit <= 0 ? DEFAULT_LIMIT : limit;
        return eventRepository.listByJob(id, size).stream()
                .map(e -> new TrainingJobStateEventResponse(e.id(), e.jobId(), e.fromState(), e.toState(),
                        e.reason(), e.actor(), e.attempt(), e.createdAt()))
                .toList();
    }
}
