/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

/** 失败重试调度：指数退避（有上限）。 */
class TrainingRetrySchedulerTest {

    private TrainingRetryScheduler scheduler() {
        return new TrainingRetryScheduler(
                mock(com.maas.training.domain.repository.TrainingJobRepository.class),
                mock(TrainingJobDispatchService.class),
                mock(com.maas.training.infrastructure.rpc.NodeJobClient.class),
                mock(com.maas.training.domain.port.TrainingCommandPort.class),
                30, 600);
    }

    @Test
    void exponentialBackoffWithCap() {
        TrainingRetryScheduler s = scheduler();
        assertEquals(30, s.backoffSeconds(0));
        assertEquals(60, s.backoffSeconds(1));
        assertEquals(120, s.backoffSeconds(2));
        assertEquals(240, s.backoffSeconds(3));
        assertEquals(480, s.backoffSeconds(4));
        assertEquals(600, s.backoffSeconds(5));
        assertEquals(600, s.backoffSeconds(20));
    }
}
