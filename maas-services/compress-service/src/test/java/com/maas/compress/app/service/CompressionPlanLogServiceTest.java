/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.app.service;

import com.maas.compress.domain.entity.CompressionStepLog;
import com.maas.compress.domain.repository.CompressionStepLogRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 步骤日志写入测试。 */
class CompressionPlanLogServiceTest {

    private final CompressionStepLogRepository repository = mock(CompressionStepLogRepository.class);
    private final CompressionPlanLogService service =
            new CompressionPlanLogService(repository, new CompressionLogRedactor());

    @Test
    void appendRedactsBeforePersist() {
        when(repository.save(any())).thenAnswer((inv) -> inv.getArgument(0));
        service.append(0L, 10L, 20L, 30L, 1L, "info",
                "password=abc /home/dev/model s3://bucket/key");
        ArgumentCaptor<CompressionStepLog> captor = ArgumentCaptor.forClass(CompressionStepLog.class);
        verify(repository).save(captor.capture());
        assertFalse(captor.getValue().message().contains("abc"));
        assertFalse(captor.getValue().message().contains("/home/dev"));
        assertFalse(captor.getValue().message().contains("bucket"));
        org.junit.jupiter.api.Assertions.assertEquals("INFO", captor.getValue().level());
    }
}
