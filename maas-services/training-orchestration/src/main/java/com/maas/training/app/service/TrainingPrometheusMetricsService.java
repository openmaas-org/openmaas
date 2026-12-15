/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.domain.vo.JobStatus;
import org.springframework.stereotype.Service;

/**
 * 训练 Prometheus 指标聚合（按状态计数）。
 *
 * <p>分层：app/service。指标来源于作业事件（trainer 上报后落库），由本服务聚合为
 * 静态抓取端点，**不让 trainer 暴露 HTTP 端点**（ADR-0015）。</p>
 */
@Service
public class TrainingPrometheusMetricsService {

    private static final String PREFIX = "maas_training_jobs";

    private final TrainingJobRepository jobRepository;

    public TrainingPrometheusMetricsService(TrainingJobRepository jobRepository) {
        this.jobRepository = jobRepository;
    }

    /** 渲染 Prometheus 文本格式指标。 */
    public String render() {
        StringBuilder sb = new StringBuilder();
        sb.append("# HELP ").append(PREFIX).append(" 按状态计数的训练任务数\n");
        sb.append("# TYPE ").append(PREFIX).append(" gauge\n");
        for (JobStatus status : JobStatus.values()) {
            long count = jobRepository.findByStatus(status).size();
            sb.append(PREFIX).append("{status=\"").append(status.wire()).append("\"} ")
                    .append(count).append('\n');
        }

        int retries = 0;
        for (TrainingJob job : jobRepository.findByStatus(JobStatus.FAILED)) {
            retries += job.getRetryCount() == null ? 0 : job.getRetryCount();
        }
        sb.append("# HELP ").append(PREFIX).append("_retry_count 失败任务累计重试次数\n");
        sb.append("# TYPE ").append(PREFIX).append("_retry_count gauge\n");
        sb.append(PREFIX).append("_retry_count ").append(retries).append('\n');
        return sb.toString();
    }
}
