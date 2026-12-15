/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.handler;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.serving.domain.entity.ImageGenTask;
import com.maas.serving.app.service.ImageGenTaskService;
import com.maas.serving.app.service.ImageGenTaskSettlementService;
import com.maas.serving.domain.port.ImageGenWorkerCatalog;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.OffsetDateTime;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

/** 图像生成结果处理：outputUri 必需、取消确认、槽位释放。 */
class ImageGenTaskResultHandlerTest {

    @Test
    void succeededWithOutputMarksTaskSucceeded() {
        ImageGenTaskService service = Mockito.mock(ImageGenTaskService.class);
        ImageGenWorkerCatalog catalog = Mockito.mock(ImageGenWorkerCatalog.class);
        ImageGenTask task = ImageGenTask.create(0L, "k", "model", "sha256:x", null, "p",
                null, 1024, 1024, 30, 7.0, 1L, "dpmpp-2m-karras", 0, 2);
        task.setId(1L);
        task.setCreatedAt(OffsetDateTime.parse("2026-10-23T12:00:00Z"));
        Mockito.when(service.get(1L)).thenReturn(task);
        ImageGenTaskResultHandler handler = new ImageGenTaskResultHandler(service, catalog, Mockito.mock(ImageGenTaskSettlementService.class));

        handler.handle("1", "imagegen-1", new WsPayloads.TaskResult(
                "succeeded", "s3://maas-app/outputs/imagegen/tenant-0/2026/10/23/1/1.png",
                null, 10L, null, 100L, false));

        verify(service).markSucceeded(1L, "imagegen-1", "maas-app",
                "outputs/imagegen/tenant-0/2026/10/23/1/1.png");
        verify(catalog).release("imagegen-1");
    }

    @Test
    void succeededWithoutOutputIsRejected() {
        ImageGenTaskService service = Mockito.mock(ImageGenTaskService.class);
        ImageGenWorkerCatalog catalog = Mockito.mock(ImageGenWorkerCatalog.class);
        ImageGenTask task = ImageGenTask.create(0L, "k", "model", "sha256:x", null, "p",
                null, 1024, 1024, 30, 7.0, 1L, "dpmpp-2m-karras", 0, 2);
        task.setId(2L);
        task.setCreatedAt(OffsetDateTime.parse("2026-10-23T12:00:00Z"));
        Mockito.when(service.get(2L)).thenReturn(task);
        ImageGenTaskResultHandler handler = new ImageGenTaskResultHandler(service, catalog, Mockito.mock(ImageGenTaskSettlementService.class));

        handler.handle("2", "imagegen-1", new WsPayloads.TaskResult(
                "succeeded", null, null, 10L, null, 100L, false));

        verify(service).markFailed(eq(2L), eq("imagegen-1"), eq("IMAGEGEN_OUTPUT_MISSING"),
                anyString());
        verify(catalog).release("imagegen-1");
    }

    @Test
    void cancelledConfirmsCancel() {
        ImageGenTaskService service = Mockito.mock(ImageGenTaskService.class);
        ImageGenWorkerCatalog catalog = Mockito.mock(ImageGenWorkerCatalog.class);
        ImageGenTaskResultHandler handler = new ImageGenTaskResultHandler(service, catalog, Mockito.mock(ImageGenTaskSettlementService.class));

        handler.handle("3", "imagegen-1", new WsPayloads.TaskResult(
                "cancelled", null, null, null, null, null, false));

        verify(service).confirmCancel(3L, "imagegen-1");
        verify(catalog).release("imagegen-1");
    }
}
