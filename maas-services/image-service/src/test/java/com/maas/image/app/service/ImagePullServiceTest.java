/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.repository.ImagePullLogRepository;
import com.maas.image.domain.repository.ImagePullTaskRepository;
import com.maas.image.domain.vo.BaseImage;
import com.maas.image.app.support.DiskSpaceGuard;
import com.maas.image.app.support.InstanceInfo;
import com.maas.image.app.support.SignatureVerifier;
import com.maas.image.app.support.WebhookNotifier;
import com.maas.image.domain.vo.ImagePullTask;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 拉取任务：排队 → 并发执行 → 进度 → 完成。 */
class ImagePullServiceTest {

    private BaseImage base() {
        return base("registered");
    }

    /** 构造指定拉取状态的基础镜像。 */
    private BaseImage base(String pullStatus) {
        return new BaseImage(1L, "docker.io/library/alpine:3.20", "sha256:d", "library/alpine", "3.20",
                "docker.io/library/alpine:3.20", null, null, null, null, null, null, null, null,
                "cpu", null, "registered", null, null, null, false, pullStatus, 0L, 0L, null,
                null, null, false, null, OffsetDateTime.now(), OffsetDateTime.now(), false);
    }

    /** 组装服务（依赖全部 mock）。 */
    private ImagePullService service(BaseImageRepository baseRepo, ImagePullTaskRepository taskRepo,
                                     ImageMirrorService mirror) {
        return service(baseRepo, taskRepo, mirror, Mockito.mock(ImagePullLogRepository.class));
    }

    /** 组装服务（可注入日志仓储以校验写入）。 */
    private ImagePullService service(BaseImageRepository baseRepo, ImagePullTaskRepository taskRepo,
                                     ImageMirrorService mirror, ImagePullLogRepository logRepo) {
        return new ImagePullService(baseRepo, taskRepo, mirror, Mockito.mock(ImageInspectionService.class),
                Mockito.mock(ScannerService.class), Mockito.mock(DiskSpaceGuard.class),
                Mockito.mock(SignatureVerifier.class), Mockito.mock(WebhookNotifier.class),
                Mockito.mock(ImageMetricsService.class), logRepo, Mockito.mock(InstanceInfo.class), 1, 2, 10, 120);
    }

    @Test
    void pullExecutesAndReportsProgress() {
        BaseImageRepository baseRepo = Mockito.mock(BaseImageRepository.class);
        ImagePullTaskRepository taskRepo = Mockito.mock(ImagePullTaskRepository.class);
        ImageMirrorService mirror = Mockito.mock(ImageMirrorService.class);
        ImageInspectionService inspection = Mockito.mock(ImageInspectionService.class);
        ScannerService contentScan = Mockito.mock(ScannerService.class);
        DiskSpaceGuard diskGuard = Mockito.mock(DiskSpaceGuard.class);
        SignatureVerifier verifier = Mockito.mock(SignatureVerifier.class);
        WebhookNotifier notifier = Mockito.mock(WebhookNotifier.class);
        ImageMetricsService metrics = Mockito.mock(ImageMetricsService.class);

        when(baseRepo.findById(1L)).thenReturn(Optional.of(base()));
        Deque<ImagePullTask> queue = new ArrayDeque<>();
        when(taskRepo.nextPending()).thenAnswer(inv -> queue.isEmpty() ? Optional.empty() : Optional.of(queue.peek()));
        Mockito.doAnswer(inv -> { queue.poll(); return null; }).when(taskRepo).markRunning(anyLong());

        when(mirror.mirror(any(), any(), any(), any(), any())).thenAnswer(inv -> {
            ImageMirrorService.PullProgress p = inv.getArgument(3);
            p.onTotal(100L);
            p.onProgress(40L);
            p.onProgress(100L);
            return new ImageMirrorService.MirrorResult("sha256:d", "reg/maas/base/alpine:3.20@sha256:d",
                    "maas/base/alpine", "3.20", java.util.List.of("linux/amd64"));
        });

        ImagePullService service = new ImagePullService(baseRepo, taskRepo, mirror, inspection, contentScan,
                diskGuard, verifier, notifier, metrics, Mockito.mock(ImagePullLogRepository.class),
                Mockito.mock(InstanceInfo.class), 1, 2, 10, 120);
        ImagePullTask queued = new ImagePullTask(9L, 0L, 1L, null, "pending", 0, 0, null, 0, 2, null,
                OffsetDateTime.now(), null, null);
        // 模拟 enqueue 后队列中有任务
        queue.add(queued);
        service.dispatch();

        verify(taskRepo, Mockito.timeout(3000)).markFinished(eq(9L), eq("succeeded"), isNull());
        verify(baseRepo, atLeastOnce()).updatePullState(eq(1L), any(), any(), any(), any(), eq("mirrored"),
                eq("mirrored"), anyLong(), anyLong(), any(), any());
    }

    @Test
    void mirroredWithSameDigestSkips() {
        BaseImageRepository baseRepo = Mockito.mock(BaseImageRepository.class);
        ImagePullTaskRepository taskRepoo = Mockito.mock(ImagePullTaskRepository.class);
        ImageMirrorService mirror = Mockito.mock(ImageMirrorService.class);
        when(baseRepo.findById(1L)).thenReturn(Optional.of(base("mirrored")));
        when(mirror.resolveDigest("docker.io/library/alpine:3.20")).thenReturn("sha256:d");

        Long taskId = service(baseRepo, taskRepoo, mirror).pull(1L, false);

        org.junit.jupiter.api.Assertions.assertEquals(-1L, taskId, "摘要未变化应跳过");
        verify(taskRepoo, Mockito.never()).save(any());
    }

    @Test
    void pausedWithSameDigestResumesTask() {
        BaseImageRepository baseRepo = Mockito.mock(BaseImageRepository.class);
        ImagePullTaskRepository taskRepoo = Mockito.mock(ImagePullTaskRepository.class);
        ImageMirrorService mirror = Mockito.mock(ImageMirrorService.class);
        when(baseRepo.findById(1L)).thenReturn(Optional.of(base("paused")));
        ImagePullTask paused = new ImagePullTask(7L, 0L, 1L, null, "paused", 0, 0, null, 0, 2, null,
                OffsetDateTime.now(), OffsetDateTime.now(), null);
        when(taskRepoo.findLatestPausedByBaseImage(1L)).thenReturn(Optional.of(paused));
        when(taskRepoo.findById(7L)).thenReturn(Optional.of(paused));

        Long taskId = service(baseRepo, taskRepoo, mirror).pull(1L, false);

        org.junit.jupiter.api.Assertions.assertEquals(7L, taskId, "暂停任务应被复用");
        verify(taskRepoo).markRetry(eq(7L), isNull(), isNull());
        verify(taskRepoo, Mockito.never()).save(any());
    }

    @Test
    void previewPausedIsResumable() {
        BaseImageRepository baseRepo = Mockito.mock(BaseImageRepository.class);
        ImagePullTaskRepository taskRepoo = Mockito.mock(ImagePullTaskRepository.class);
        ImageMirrorService mirror = Mockito.mock(ImageMirrorService.class);
        when(baseRepo.findById(1L)).thenReturn(Optional.of(base("paused")));
        when(mirror.resolveDigest("docker.io/library/alpine:3.20")).thenReturn("sha256:d");
        when(taskRepoo.findLatestPausedByBaseImage(1L)).thenReturn(Optional.of(
                new ImagePullTask(7L, 0L, 1L, null, "paused", 0, 0, null, 0, 2, null,
                        OffsetDateTime.now(), OffsetDateTime.now(), null)));

        ImagePullService.PullPreview pv = service(baseRepo, taskRepoo, mirror).preview(1L);

        org.junit.jupiter.api.Assertions.assertFalse(pv.same(), "本地不可用时不应判定摘要未变化");
        org.junit.jupiter.api.Assertions.assertTrue(pv.resumable(), "暂停态应可恢复");
    }

    @Test
    void pauseThenResumeClearsCancelFlagAndSucceeds() {
        BaseImageRepository baseRepo = Mockito.mock(BaseImageRepository.class);
        ImagePullTaskRepository taskRepoo = Mockito.mock(ImagePullTaskRepository.class);
        ImageMirrorService mirror = Mockito.mock(ImageMirrorService.class);
        when(baseRepo.findById(1L)).thenReturn(Optional.of(base("paused")));
        when(taskRepoo.findActiveByBaseImage(1L)).thenReturn(Optional.empty());
        when(taskRepoo.findLatestPausedByBaseImage(1L)).thenReturn(Optional.empty());
        Deque<ImagePullTask> queue = new ArrayDeque<>();
        when(taskRepoo.nextPending()).thenAnswer(inv -> queue.isEmpty() ? Optional.empty() : Optional.of(queue.peek()));
        Mockito.doAnswer(inv -> { queue.poll(); return null; }).when(taskRepoo).markRunning(anyLong());
        when(mirror.mirror(any(), any(), any(), any(), any())).thenAnswer(inv -> {
            ImageMirrorService.PullProgress p = inv.getArgument(3);
            p.onTotal(100L);
            p.onProgress(50L);
            p.onProgress(100L);
            return new ImageMirrorService.MirrorResult("sha256:d", "reg/maas/base/alpine:3.20@sha256:d",
                    "maas/base/alpine", "3.20", java.util.List.of("linux/amd64"));
        });
        ImagePullService svc = service(baseRepo, taskRepoo, mirror);
        queue.add(new ImagePullTask(11L, 0L, 1L, null, "pending", 0, 0, null, 0, 2, null,
                OffsetDateTime.now(), null, null));

        svc.pause(1L);
        svc.pull(1L, false);
        svc.dispatch();

        verify(taskRepoo, Mockito.timeout(3000)).markFinished(eq(11L), eq("succeeded"), isNull());
    }

    @Test
    void pullWritesLogOnSuccess() {
        BaseImageRepository baseRepo = Mockito.mock(BaseImageRepository.class);
        ImagePullTaskRepository taskRepoo = Mockito.mock(ImagePullTaskRepository.class);
        ImageMirrorService mirror = Mockito.mock(ImageMirrorService.class);
        ImagePullLogRepository logRepo = Mockito.mock(ImagePullLogRepository.class);
        when(baseRepo.findById(1L)).thenReturn(Optional.of(base("registered")));
        Deque<ImagePullTask> queue = new ArrayDeque<>();
        when(taskRepoo.nextPending()).thenAnswer(inv -> queue.isEmpty() ? Optional.empty() : Optional.of(queue.peek()));
        Mockito.doAnswer(inv -> { queue.poll(); return null; }).when(taskRepoo).markRunning(anyLong());
        when(mirror.mirror(any(), any(), any(), any(), any())).thenAnswer(inv -> {
            ImageMirrorService.PullProgress p = inv.getArgument(3);
            p.onTotal(100L);
            ImageMirrorService.PullProgress pp = p;
            pp.onLog("INFO", "复制层 sha256:x");
            pp.onProgress(100L);
            return new ImageMirrorService.MirrorResult("sha256:d", "reg/maas/base/alpine:3.20@sha256:d",
                    "maas/base/alpine", "3.20", java.util.List.of("linux/amd64"));
        });
        queue.add(new ImagePullTask(21L, 0L, 1L, null, "pending", 0, 0, null, 0, 2, null,
                OffsetDateTime.now(), null, null));

        service(baseRepo, taskRepoo, mirror, logRepo).dispatch();

        verify(logRepo, Mockito.timeout(3000)).append(eq(1L), eq(21L), Mockito.anyInt(), eq("INFO"),
                org.mockito.ArgumentMatchers.contains("拉取成功"), any());
    }

    @Test
    void previewRegisteredNotLocalIsNotSame() {
        BaseImageRepository baseRepo = Mockito.mock(BaseImageRepository.class);
        ImagePullTaskRepository taskRepoo = Mockito.mock(ImagePullTaskRepository.class);
        ImageMirrorService mirror = Mockito.mock(ImageMirrorService.class);
        when(baseRepo.findById(1L)).thenReturn(Optional.of(base("registered")));
        when(mirror.resolveDigest("docker.io/library/alpine:3.20")).thenReturn("sha256:d");
        when(taskRepoo.findLatestPausedByBaseImage(1L)).thenReturn(Optional.empty());

        ImagePullService.PullPreview pv = service(baseRepo, taskRepoo, mirror).preview(1L);

        org.junit.jupiter.api.Assertions.assertFalse(pv.same(), "未拉取（本地不可用）不应提示摘要未变化");
        org.junit.jupiter.api.Assertions.assertFalse(pv.resumable());
        org.junit.jupiter.api.Assertions.assertFalse(pv.localAvailable());
    }
}
