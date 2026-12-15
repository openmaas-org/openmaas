/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.entity;

import com.maas.serving.domain.vo.ImageGenStatus;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 图像生成任务状态迁移。 */
class ImageGenTaskTest {

    private static ImageGenTask task() {
        return ImageGenTask.create(0L, "k1", "sdxl", "base-digest", null,
                "a cat", null, 1024, 1024, 30, 7.0, 1L, "DPM++ 2M", 0, 2);
    }

    @Test
    void happyPathTransitions() {
        ImageGenTask task = task();
        task.lease("w1", OffsetDateTime.now().plusSeconds(60));
        assertEquals(ImageGenStatus.LEASED, task.getStatus());
        task.markLoading(OffsetDateTime.now().plusSeconds(60));
        task.markRunning(OffsetDateTime.now().plusSeconds(60));
        task.markPostprocessing(OffsetDateTime.now().plusSeconds(60));
        task.succeed("bucket", "images/1.png");
        assertEquals(ImageGenStatus.SUCCEEDED, task.getStatus());
        assertEquals("images/1.png", task.getOutputKey());
    }

    @Test
    void rejectInvalidTransition() {
        ImageGenTask task = task();
        assertThrows(IllegalStateException.class,
                () -> task.markRunning(OffsetDateTime.now().plusSeconds(60)));
    }

    @Test
    void requeueAfterLeaseExpired() {
        ImageGenTask task = task();
        task.lease("w1", OffsetDateTime.now().plusSeconds(60));
        task.requeueAfterLeaseExpired();
        assertEquals(ImageGenStatus.QUEUED, task.getStatus());
        assertEquals(1, task.getAttempts());
    }
}
