/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.domain.repository;

import com.maas.training.domain.vo.TrainingJobStateEvent;

import com.maas.common.core.result.PageResult;

import java.util.List;

/** 训练任务状态事件仓储（ADR-0009 P5）。分层：domain。 */
public interface TrainingJobStateEventRepository {

    /**
     * 追加状态事件（幂等键去重）。
     *
     * @param jobId     任务 ID
     * @param tenantId  租户 ID
     * @param fromState 源状态（可空）
     * @param toState   目标状态
     * @param reason    原因码
     * @param actor     触发者
     * @param attempt   重试次数
     */
    void append(Long jobId, Long tenantId, String fromState, String toState,
                String reason, String actor, Integer attempt);

    /**
     * 查询任务状态事件（升序）。
     *
     * @param jobId 任务 ID
     * @param limit 条数上限
     * @return 事件列表
     */
    List<TrainingJobStateEvent> listByJob(Long jobId, int limit);

    /**
     * 分页查询（时间升序）。
     *
     * @param jobId 任务 ID
     * @param page  页码
     * @param size  每页
     * @return 分页结果
     */
    PageResult<TrainingJobStateEvent> pageByJob(Long jobId, long page, long size);
}
