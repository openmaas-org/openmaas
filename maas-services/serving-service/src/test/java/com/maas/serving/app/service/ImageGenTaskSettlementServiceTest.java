/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.serving.domain.entity.ImageGenTask;
import com.maas.serving.domain.port.ModelServiceAuditPort;
import com.maas.serving.domain.vo.ImageGenStatus;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** 图片生成终态 GPU 结算与审计测试。 */
class ImageGenTaskSettlementServiceTest {

    @Test
    void settlesGpuSecondsAndAudit() {
        ConsoleQuotaService quota = mock(ConsoleQuotaService.class);
        ModelServiceAuditPort audit = mock(ModelServiceAuditPort.class);
        ImageGenTask task = ImageGenTask.create(0L, "idem", "sdxl", "digest", null,
                "prompt", null, 1024, 1024, 30, 7, 1L, "euler", 0, 2);
        task.setId(9L);
        task.setCreatedBy("admin");
        task.setCreatedByName("admin");
        task.setStatus(ImageGenStatus.SUCCEEDED);
        task.setStartedAt(OffsetDateTime.now().minusSeconds(42));
        task.setFinishedAt(OffsetDateTime.now());

        new ImageGenTaskSettlementService(quota, audit).settle(task, "imagegen.complete");

        verify(quota).addGpuSeconds(0L, "admin", 42L);
        verify(audit).recordForUser(eq(0L), eq("admin"), eq("admin"),
                eq("imagegen.complete"), eq("model-service"), eq("9"), anyMap());
    }
}
