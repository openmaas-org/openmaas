/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.serving.domain.entity.ImageGenTask;
import com.maas.serving.domain.port.ImageGenCommandPort;
import com.maas.serving.domain.port.ImageGenWorkerCatalog;
import com.maas.serving.domain.vo.ImageGenStatus;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 图像生成调度：能力选择、领取、下发失败回退。 */
class ImageGenDispatchServiceTest {

    private static ImageGenTask task(Long id, String baseUri) {
        ImageGenTask task = ImageGenTask.create(1L, "idem-" + id, "sdxl", baseUri,
                "base-digest", null, null, "a cat", null, 1024, 1024, 30, 7.0,
                1L, "dpmpp-2m-karras", 0, 2);
        task.setId(id);
        return task;
    }

    @Test
    void dispatchLeasesAndAssignsCompatibleWorker() {
        ImageGenTaskService taskService = Mockito.mock(ImageGenTaskService.class);
        ImageGenWorkerCatalog catalog = Mockito.mock(ImageGenWorkerCatalog.class);
        ImageGenCommandPort commandPort = Mockito.mock(ImageGenCommandPort.class);
        ImageGenTask queued = task(1L, "s3://maas-models/base/sdxl/");
        ImageGenTask leased = task(1L, "s3://maas-models/base/sdxl/");
        leased.lease("imagegen-1", OffsetDateTime.now().plusSeconds(60));
        when(taskService.queuedTasks(50)).thenReturn(List.of(queued));
        when(catalog.acquire(1L, 1024, 1024, false, "dpmpp-2m-karras", false, "base-digest"))
                .thenReturn(Optional.of(new ImageGenWorkerCatalog.Worker(
                        "imagegen-1", 1024, true, List.of("dpmpp-2m-karras"), null)));
        when(taskService.leaseTask(1L, "imagegen-1")).thenReturn(Optional.of(leased));
        ImageGenDispatchService service = new ImageGenDispatchService(taskService, catalog, commandPort);

        service.dispatch();

        verify(commandPort).assign(leased);
        verify(catalog, never()).release(anyString());
    }

    @Test
    void conditionTaskRequiresConditionCapableWorker() {
        ImageGenTaskService taskService = Mockito.mock(ImageGenTaskService.class);
        ImageGenWorkerCatalog catalog = Mockito.mock(ImageGenWorkerCatalog.class);
        ImageGenCommandPort commandPort = Mockito.mock(ImageGenCommandPort.class);
        ImageGenTask queued = task(6L, "s3://maas-models/base/qwen/");
        ImageGenTask leased = task(6L, "s3://maas-models/base/qwen/");
        leased.lease("imagegen-condition", OffsetDateTime.now().plusSeconds(60));
        when(taskService.queuedTasks(50)).thenReturn(List.of(queued));
        when(taskService.hasCondition(6L)).thenReturn(true);
        when(catalog.hasOnlineWorkers(1L)).thenReturn(true);
        when(catalog.hasCompatibleWorker(1L, 1024, 1024, false,
                "dpmpp-2m-karras", true)).thenReturn(true);
        when(catalog.acquire(1L, 1024, 1024, false,
                "dpmpp-2m-karras", true, "base-digest"))
                .thenReturn(Optional.of(new ImageGenWorkerCatalog.Worker(
                        "imagegen-condition", 1024, true,
                        List.of("dpmpp-2m-karras"), null, true)));
        when(taskService.leaseTask(6L, "imagegen-condition")).thenReturn(Optional.of(leased));
        ImageGenDispatchService service = new ImageGenDispatchService(
                taskService, catalog, commandPort);

        service.dispatch();

        verify(commandPort).assign(leased);
        verify(catalog).acquire(1L, 1024, 1024, false,
                "dpmpp-2m-karras", true, "base-digest");
    }

    @Test
    void missingBaseUriFailsQueuedTask() {
        ImageGenTaskService taskService = Mockito.mock(ImageGenTaskService.class);
        ImageGenWorkerCatalog catalog = Mockito.mock(ImageGenWorkerCatalog.class);
        ImageGenCommandPort commandPort = Mockito.mock(ImageGenCommandPort.class);
        when(taskService.queuedTasks(50)).thenReturn(List.of(task(2L, null)));
        ImageGenDispatchService service = new ImageGenDispatchService(taskService, catalog, commandPort);

        service.dispatch();

        verify(taskService).failQueued(eq(2L), eq("MODEL_URI_MISSING"), anyString());
        verify(catalog, never()).acquire(anyLong(), anyInt(), anyInt(), anyBoolean(), any(), any());
    }

    @Test
    void assignFailureRequeuesAndReleasesSlot() {
        ImageGenTaskService taskService = Mockito.mock(ImageGenTaskService.class);
        ImageGenWorkerCatalog catalog = Mockito.mock(ImageGenWorkerCatalog.class);
        ImageGenCommandPort commandPort = Mockito.mock(ImageGenCommandPort.class);
        ImageGenTask queued = task(3L, "s3://maas-models/base/sdxl/");
        ImageGenTask leased = task(3L, "s3://maas-models/base/sdxl/");
        leased.lease("imagegen-1", OffsetDateTime.now().plusSeconds(60));
        when(taskService.queuedTasks(50)).thenReturn(List.of(queued));
        when(catalog.acquire(anyLong(), anyInt(), anyInt(), anyBoolean(), any(), anyBoolean(), any()))
                .thenReturn(Optional.of(new ImageGenWorkerCatalog.Worker(
                        "imagegen-1", 1024, true, List.of("dpmpp-2m-karras"), null)));
        when(taskService.leaseTask(3L, "imagegen-1")).thenReturn(Optional.of(leased));
        Mockito.doThrow(new IllegalStateException("ws down"))
                .when(commandPort).assign(leased);
        ImageGenDispatchService service = new ImageGenDispatchService(taskService, catalog, commandPort);

        service.dispatch();

        verify(taskService).requeueLease(3L, "imagegen-1");
        verify(catalog).release("imagegen-1");
    }


    @Test
    void onlineWorkerWithoutCapabilityFailsFast() {
        ImageGenTaskService taskService = Mockito.mock(ImageGenTaskService.class);
        ImageGenWorkerCatalog catalog = Mockito.mock(ImageGenWorkerCatalog.class);
        ImageGenCommandPort commandPort = Mockito.mock(ImageGenCommandPort.class);
        ImageGenTask tooLarge = task(5L, "s3://maas-models/base/sdxl/");
        tooLarge.setWidth(1024);
        tooLarge.setHeight(1536);
        when(taskService.queuedTasks(50)).thenReturn(List.of(tooLarge));
        when(catalog.hasOnlineWorkers(1L)).thenReturn(true);
        when(catalog.hasCompatibleWorker(1L, 1024, 1536, false, "dpmpp-2m-karras", false))
                .thenReturn(false);
        when(catalog.list(1L)).thenReturn(List.of(
                new ImageGenWorkerCatalog.Slot("imagegen-1", false, 1024, null)));
        ImageGenDispatchService service = new ImageGenDispatchService(taskService, catalog, commandPort);

        service.dispatch();

        verify(taskService).failQueued(eq(5L), eq("NO_CAPABLE_WORKER"), contains("1536"));
        verify(catalog, never()).acquire(anyLong(), anyInt(), anyInt(), anyBoolean(), any(), any());
    }

    @Test
    void cancelSendsToBoundWorker() {
        ImageGenTaskService taskService = Mockito.mock(ImageGenTaskService.class);
        ImageGenWorkerCatalog catalog = Mockito.mock(ImageGenWorkerCatalog.class);
        ImageGenCommandPort commandPort = Mockito.mock(ImageGenCommandPort.class);
        ImageGenTask running = task(4L, "s3://maas-models/base/sdxl/");
        running.lease("imagegen-1", OffsetDateTime.now().plusSeconds(60));
        running.markLoading(OffsetDateTime.now().plusSeconds(60));
        running.markRunning(OffsetDateTime.now().plusSeconds(60));
        ImageGenDispatchService service = new ImageGenDispatchService(taskService, catalog, commandPort);

        service.cancelIfActive(running);

        verify(commandPort).cancel(running, "user");
    }
}
