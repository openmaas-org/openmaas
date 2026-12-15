/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.maas.training.app.support.HeartbeatPolicy;
import com.maas.training.domain.entity.TrainingJob;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;

/**
 * 作业心跳刷新（ADR-0009 P4）：progress/log 事件更新静默超时截止。
 *
 * <p>分层：app/service。带节流：仅当截止将过半时才刷新，避免每条日志都写库。</p>
 */
@Service
public class TrainingHeartbeatService {

    private final HeartbeatPolicy policy;

    public TrainingHeartbeatService(HeartbeatPolicy policy) {
        this.policy = policy;
    }

    /**
     * 按相位刷新截止时间（必要时）。
     *
     * @param job   任务
     * @param phase 相位（可空）
     */
    public void refresh(TrainingJob job, String phase) {
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime current = job.getHeartbeatDeadline();
        long timeout = policy.timeoutSeconds(job.getHeartbeatSeconds(), phase);
        boolean shouldRefresh = current == null
                || current.minusSeconds(timeout / 2).isBefore(now);
        if (shouldRefresh) {
            job.setHeartbeatDeadline(now.plusSeconds(timeout));
        }
    }
}
