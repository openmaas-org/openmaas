/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.serving.app.dto.ImageGenTaskCreateCmd;
import com.maas.serving.domain.entity.ImageGenTask;
import com.maas.serving.domain.port.ImageGenWorkerCatalog;
import com.maas.serving.domain.repository.ImageGenTaskRepository;
import com.maas.serving.domain.vo.ImageGenStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 图像生成任务服务：幂等、背压、取消、租约回收。 */
class ImageGenTaskServiceTest {

    private static final ImageGenTaskCreateCmd CMD = new ImageGenTaskCreateCmd(
            "idem-1", "sdxl", null, null, null, "s3://maas-models/base/sdxl/",
            "base-digest", null, null,
            "a cat", null, 1024, 1024, 30, 7.0, 1L, "DPM++ 2M", 0, false, null, 12, null, null, null, null);

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    @Test
    void createIsIdempotent() {
        ImageGenTaskRepository repo = Mockito.mock(ImageGenTaskRepository.class);
        ImageGenTask existing = ImageGenTask.create(0L, "idem-1", "sdxl", "base-digest", null,
                "a cat", null, 1024, 1024, 30, 7.0, 1L, "DPM++ 2M", 0, 2);
        when(repo.findByIdempotencyKey(0L, "idem-1")).thenReturn(Optional.of(existing));
        ImageGenTaskService service = new ImageGenTaskService(repo, 6, 60, 2, 120);
        TenantContext.set(0L);

        assertEquals(existing, service.create(CMD));
        Mockito.verify(repo, Mockito.never()).save(any());
    }

    @Test
    void adapterArtifactIdResolvesUriAndDigest() {
        ImageGenTaskRepository repo = Mockito.mock(ImageGenTaskRepository.class);
        ImageGenAssetResolver resolver = Mockito.mock(ImageGenAssetResolver.class);
        when(resolver.resolveAdapter(3L, 1L)).thenReturn(
                new ImageGenAssetResolver.ResolvedAsset("s3://maas-models/lora/", "sha256:lora"));
        when(repo.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        ImageGenTaskService service = new ImageGenTaskService(repo, 6, 60, 2, 120, resolver);
        TenantContext.set(0L);

        ImageGenTask task = service.create(new ImageGenTaskCreateCmd(
                "idem-lora", "sdxl", 1L, null, 3L, "s3://maas-models/base/sdxl/",
                "base-digest", null, null, "a cat", null, 1024, 1024, 30, 7.0,
                1L, "DPM++ 2M", 0, false, null, 12, null, null, null, null));

        assertEquals("s3://maas-models/lora/", task.getAdapterUri());
        assertEquals("sha256:lora", task.getAdapterDigest());
        assertEquals(3L, task.getAdapterArtifactId());
    }


    @Test
    void createFailsFastWhenOnlineWorkersCannotHandleTask() {
        ImageGenTaskRepository repo = Mockito.mock(ImageGenTaskRepository.class);
        ImageGenWorkerCatalog catalog = Mockito.mock(ImageGenWorkerCatalog.class);
        when(repo.findByIdempotencyKey(0L, "idem-1")).thenReturn(Optional.empty());
        when(catalog.hasOnlineWorkers(0L)).thenReturn(true);
        when(catalog.hasCompatibleWorker(0L, 1024, 1024, false, "dpmpp-2m-karras", false))
                .thenReturn(false);
        when(catalog.list(0L)).thenReturn(List.of(
                new ImageGenWorkerCatalog.Slot("imagegen-1", false, 1024, null)));
        ImageGenTaskService service = new ImageGenTaskService(repo, 6, 60, 2, 300, null, catalog);
        TenantContext.set(0L);

        BizException ex = assertThrows(BizException.class, () -> service.create(CMD));

        assertEquals(ErrorCode.IMAGEGEN_NO_CAPABLE_WORKER, ex.getErrorCode());
        Mockito.verify(repo, Mockito.never()).save(any());
    }

    @Test
    void queueFullRejectsNewTask() {
        ImageGenTaskRepository repo = Mockito.mock(ImageGenTaskRepository.class);
        when(repo.findByIdempotencyKey(0L, "idem-1")).thenReturn(Optional.empty());
        when(repo.countByStatus(ImageGenStatus.QUEUED)).thenReturn(6L);
        ImageGenTaskService service = new ImageGenTaskService(repo, 6, 60, 2, 120);
        TenantContext.set(0L);

        BizException ex = assertThrows(BizException.class, () -> service.create(CMD));
        assertEquals(ErrorCode.IMAGEGEN_QUEUE_FULL, ex.getErrorCode());
    }

    @Test
    void cancelQueuedMovesToCancelled() {
        ImageGenTaskRepository repo = Mockito.mock(ImageGenTaskRepository.class);
        ImageGenTask task = ImageGenTask.create(0L, "idem-1", "sdxl", "base-digest", null,
                "a cat", null, 1024, 1024, 30, 7.0, 1L, "DPM++ 2M", 0, 2);
        when(repo.findById(1L)).thenReturn(Optional.of(task));
        ImageGenTaskService service = new ImageGenTaskService(repo, 6, 60, 2, 120);
        TenantContext.set(0L);

        ImageGenTask result = service.cancel(1L);

        assertEquals(ImageGenStatus.CANCELLED, result.getStatus());
        verify(repo).update(task);
    }

    @Test
    void reaperSkipsQueueTimeoutWhenUnlimited() {
        ImageGenTaskRepository repo = Mockito.mock(ImageGenTaskRepository.class);
        when(repo.findExpiredLeases(any(), Mockito.anyInt())).thenReturn(List.of());
        ImageGenTaskService service = new ImageGenTaskService(repo, 50, 60, 2, 0);

        assertEquals(0, service.reapExpired(10));

        Mockito.verify(repo, Mockito.never())
                .findTimedOutQueued(any(), Mockito.anyInt());
    }

    @Test
    void reaperRequeuesOrFailsExpired() {
        ImageGenTaskRepository repo = Mockito.mock(ImageGenTaskRepository.class);
        ImageGenTask retry = ImageGenTask.create(0L, "a", "sdxl", "d", null, "p", null,
                1024, 1024, 30, 7.0, 1L, "DPM++ 2M", 0, 2);
        retry.setId(1L);
        retry.setAttempts(1);
        ImageGenTask exhausted = ImageGenTask.create(0L, "b", "sdxl", "d", null, "p", null,
                1024, 1024, 30, 7.0, 1L, "DPM++ 2M", 0, 1);
        exhausted.setId(2L);
        exhausted.setAttempts(1);
        when(repo.findExpiredLeases(any(), Mockito.anyInt())).thenReturn(List.of(retry, exhausted));
        when(repo.requeueExpired(any(), any())).thenReturn(true);
        when(repo.failExpired(any(), any(), any(), any())).thenReturn(true);
        ImageGenTaskService service = new ImageGenTaskService(repo, 6, 60, 2, 120);

        assertEquals(2, service.reapExpired(10));
        verify(repo).requeueExpired(eq(1L), any());
        verify(repo).failExpired(eq(2L), any(), any(), any());
    }

    @Test
    void workerRestartRequeuesActiveTaskWithRecoveryPriority() {
        ImageGenTaskRepository repo = Mockito.mock(ImageGenTaskRepository.class);
        ImageGenTask task = ImageGenTask.create(0L, "restart-1", "sdxl", "base-digest", null,
                "a cat", null, 1024, 1024, 30, 7.0, 1L, "DPM++ 2M", 0, 2);
        task.setId(11L);
        task.setWorkerId("imagegen-1");
        task.setStatus(ImageGenStatus.RUNNING);
        when(repo.findActiveByWorker("imagegen-1")).thenReturn(List.of(task));
        when(repo.requeueAfterWorkerRestart(11L, "imagegen-1", 100)).thenReturn(true);

        ImageGenTaskService service = new ImageGenTaskService(repo, 6, 60, 2, 0, null, null);
        int recovered = service.reconcileWorkerOnRegister("imagegen-1", "boot-2", List.of());

        assertEquals(1, recovered);
        verify(repo).requeueAfterWorkerRestart(11L, "imagegen-1", 100);
        Mockito.verify(repo, Mockito.never()).update(any());
    }

    @Test
    void workerRestartStopsAfterRecoveryLimit() {
        ImageGenTaskRepository repo = Mockito.mock(ImageGenTaskRepository.class);
        ImageGenTask task = ImageGenTask.create(0L, "restart-2", "sdxl", "base-digest", null,
                "a cat", null, 1024, 1024, 30, 7.0, 1L, "DPM++ 2M", 0, 2);
        task.setId(12L);
        task.setWorkerId("imagegen-1");
        task.setStatus(ImageGenStatus.RUNNING);
        task.setRecoveryCount(3);
        when(repo.findActiveByWorker("imagegen-1")).thenReturn(List.of(task));

        ImageGenTaskService service = new ImageGenTaskService(repo, 6, 60, 2, 0, null, null);
        int recovered = service.reconcileWorkerOnRegister("imagegen-1", "boot-2", List.of());

        assertEquals(0, recovered);
        assertEquals(ImageGenStatus.FAILED, task.getStatus());
        assertEquals("WORKER_RESTARTED_EXHAUSTED", task.getErrorCode());
        verify(repo).update(task);
        Mockito.verify(repo, Mockito.never()).requeueAfterWorkerRestart(any(), any(), any(Integer.class));
    }

    @Test
    void workerRestartKeepsTasksReportedByNewProcess() {
        ImageGenTaskRepository repo = Mockito.mock(ImageGenTaskRepository.class);
        ImageGenTask task = ImageGenTask.create(0L, "restart-3", "sdxl", "base-digest", null,
                "a cat", null, 1024, 1024, 30, 7.0, 1L, "DPM++ 2M", 0, 2);
        task.setId(13L);
        task.setWorkerId("imagegen-1");
        task.setStatus(ImageGenStatus.RUNNING);
        when(repo.findActiveByWorker("imagegen-1")).thenReturn(List.of(task));

        ImageGenTaskService service = new ImageGenTaskService(repo, 6, 60, 2, 0, null, null);
        int recovered = service.reconcileWorkerOnRegister("imagegen-1", "boot-2",
                List.of("13"));

        assertEquals(0, recovered);
        Mockito.verify(repo, Mockito.never()).requeueAfterWorkerRestart(any(), any(), any(Integer.class));
    }


    @Test
    void leaseTokenMismatchRejectsStaleWorkerResult() {
        ImageGenTaskRepository repo = Mockito.mock(ImageGenTaskRepository.class);
        ImageGenTask task = ImageGenTask.create(0L, "token-1", "sdxl", "base-digest", null,
                "a cat", null, 1024, 1024, 30, 7.0, 1L, "DPM++ 2M", 0, 2);
        task.setId(14L);
        task.setWorkerId("imagegen-1");
        task.setStatus(ImageGenStatus.RUNNING);
        task.setLeaseToken("lease-2");
        when(repo.findById(14L)).thenReturn(Optional.of(task));
        TenantContext.set(0L);
        ImageGenTaskService service = new ImageGenTaskService(repo, 6, 60, 2, 0, null, null);

        assertThrows(BizException.class,
                () -> service.markFailed(14L, "imagegen-1", "ERR", "stale", "lease-1"));
        Mockito.verify(repo, Mockito.never()).update(any());
    }
}
