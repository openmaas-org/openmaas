/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.maas.training.app.port.JobLifecyclePort;
import com.maas.training.app.support.JobTransitionContext;
import com.maas.training.domain.entity.TrainingJob;
import org.springframework.stereotype.Service;

/**
 * 生命周期端口实现（ADR-0009 P6）：operator 操作统一经此，审计 actor=operator。
 *
 * <p>分层：app/service。</p>
 */
@Service
public class JobLifecycleService implements JobLifecyclePort {

    private final TrainingJobCommandService commandService;

    public JobLifecycleService(TrainingJobCommandService commandService) {
        this.commandService = commandService;
    }

    @Override
    public TrainingJob pause(Long id) {
        return JobTransitionContext.as("operator", () -> commandService.pause(id));
    }

    @Override
    public TrainingJob cancel(Long id) {
        return JobTransitionContext.as("operator", () -> commandService.cancel(id));
    }

    @Override
    public TrainingJob resume(Long id) {
        return JobTransitionContext.as("operator", () -> commandService.resume(id));
    }

    @Override
    public TrainingJob retry(Long id) {
        return JobTransitionContext.as("operator", () -> commandService.retry(id));
    }

    @Override
    public TrainingJob abandon(Long id) {
        return JobTransitionContext.as("operator", () -> commandService.abandon(id));
    }

    @Override
    public TrainingJob revive(Long id) {
        return JobTransitionContext.as("operator", () -> commandService.revive(id));
    }
}
