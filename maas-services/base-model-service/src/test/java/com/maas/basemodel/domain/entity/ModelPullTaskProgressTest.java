/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.entity;

import com.maas.basemodel.domain.vo.PullStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 拉取进度口径：单调不回退、下载量不超过总量、封顶 99。 */
class ModelPullTaskProgressTest {

    private ModelPullTask running() {
        ModelPullTask t = new ModelPullTask();
        t.setStatus(PullStatus.RUNNING);
        return t;
    }

    @Test
    void byteProgressAndClamp() {
        ModelPullTask t = running();
        t.updateProgress(500L, 1000L, 1, 4);
        assertEquals(50, t.getProgress());
        t.updateProgress(2000L, 1000L, 4, 4);
        assertEquals(1000L, t.getDownloadedBytes());
        assertEquals(99, t.getProgress());
    }

    @Test
    void noRegressOnResumeReset() {
        ModelPullTask t = running();
        t.updateProgress(800L, 1000L, 3, 4);
        int first = t.getProgress();
        // 恢复时上报 0（如 Runtime 重置）→ 不得回退
        t.updateProgress(0L, 1000L, 0, 4);
        assertTrue(t.getProgress() >= first);
        assertEquals(800L, t.getDownloadedBytes());
    }

    @Test
    void completedFilesMonotonic() {
        ModelPullTask t = running();
        t.updateProgress(500L, 1000L, 3, 4);
        t.updateProgress(600L, 1000L, 1, 4);
        assertEquals(3, t.getCompletedFiles());
    }
}
