/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** GPU 告警定时评估（默认每分钟）。 */
@Component
public class GpuAlertEvaluator {

    private final GpuAlertService alertService;

    public GpuAlertEvaluator(GpuAlertService alertService) {
        this.alertService = alertService;
    }

    /** 周期评估全部启用规则。 */
    @Scheduled(initialDelayString = "${maas.gpu.alert.initial-delay-ms:45000}",
            fixedDelayString = "${maas.gpu.alert.interval-ms:60000}")
    public void evaluate() {
        alertService.evaluate();
    }
}
