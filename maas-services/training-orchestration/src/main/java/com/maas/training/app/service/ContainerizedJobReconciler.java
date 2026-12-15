/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.domain.vo.JobStatus;
import com.maas.training.infrastructure.rpc.NodeJobClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 容器化作业启动对账（F4）：training 重启后，running 的容器化任务无法确认容器状态，
 * 置 failed 以避免永久 running（与 WS runtime 的 reconcileOnRegister 一致）。
 *
 * <p>分层：app/service。</p>
 */
@Component
public class ContainerizedJobReconciler implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ContainerizedJobReconciler.class);

    private final NodeJobClient nodeJobClient;
    private final TrainingJobRepository jobRepository;

    public ContainerizedJobReconciler(NodeJobClient nodeJobClient, TrainingJobRepository jobRepository) {
        this.nodeJobClient = nodeJobClient;
        this.jobRepository = jobRepository;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!nodeJobClient.containerized()) {
            return;
        }
        int failed = 0;
        for (TrainingJob job : jobRepository.findByStatus(JobStatus.RUNNING)) {
            job.markFailed("training service restarted; 容器化作业状态未知");
            jobRepository.update(job);
            failed++;
        }
        if (failed > 0) {
            log.warn("[JOB RECONCILE] marked {} containerized running job(s) failed on startup", failed);
        }
    }
}
