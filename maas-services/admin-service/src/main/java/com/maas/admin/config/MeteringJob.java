/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.config;

import com.maas.admin.app.service.MeteringService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * 每日计量任务（默认 01:10 汇总昨日用量）。
 *
 * <p>分层：bootstrap/config。</p>
 */
@Component
@ConditionalOnProperty(name = "maas.admin.metering-enabled", havingValue = "true", matchIfMissing = true)
public class MeteringJob {

    private final MeteringService meteringService;

    public MeteringJob(MeteringService meteringService) {
        this.meteringService = meteringService;
    }

    /** 每日汇总昨日。 */
    @Scheduled(cron = "${maas.admin.metering-cron:0 10 1 * * *}")
    public void daily() {
        meteringService.refresh(LocalDate.now().minusDays(1));
    }
}
