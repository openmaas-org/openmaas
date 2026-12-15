/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.common.core.tenant.TenantContext;
import com.maas.serving.adapter.web.dto.ImageGenWorkerView;
import com.maas.serving.domain.port.ImageGenWorkerCatalog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

/** 图像生成 worker 驻留状态映射。 */
@ExtendWith(MockitoExtension.class)
class ImageGenQueueStatusServiceTest {

    @Mock
    private ImageGenTaskService taskService;

    @Mock
    private ImageGenWorkerCatalog workerCatalog;

    @InjectMocks
    private ImageGenQueueStatusService service;

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    void workersExposeLoadedDigestAndBusyState() {
        TenantContext.set(1L);
        when(workerCatalog.list(anyLong())).thenReturn(List.of(
                new ImageGenWorkerCatalog.Slot("worker-a", false, 1024, "sha256:base",
                        false, "qwen-image", 1200, 1600, "2026-10-31T10:00:00Z",
                        "2026-10-31T10:05:00Z", 180),
                new ImageGenWorkerCatalog.Slot("worker-b", true, 1536, null)));

        List<ImageGenWorkerView> workers = service.workers();

        assertEquals(2, workers.size());
        assertTrue(workers.get(0).loaded());
        assertEquals("sha256:base", workers.get(0).loadedBaseDigest());
        assertEquals("qwen-image", workers.get(0).loadedModelId());
        assertEquals(1200, workers.get(0).loadedVramMb());
        assertEquals(1600, workers.get(0).peakVramMb());
        assertEquals("2026-10-31T10:05:00Z", workers.get(0).lastUsedAt());
        assertEquals(180, workers.get(0).idleTtlSeconds());
        assertFalse(workers.get(1).loaded());
        assertNull(workers.get(1).loadedBaseDigest());
    }
}
