/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.entity;

import com.maas.dataset.domain.vo.ImportStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 导入进度口径：字节驱动、单调不回退、复用字节、封顶 99。 */
class DatasetImportTaskProgressTest {

    private DatasetImportTask task() {
        DatasetImportTask t = new DatasetImportTask();
        t.setStatus(ImportStatus.RUNNING);
        return t;
    }

    @Test
    void byteDrivenProgressAndClamp() {
        DatasetImportTask t = task();
        t.updateProgress(10, 500L, 1000L, 1, 4, 0L);
        assertEquals(50, t.getProgress());
        // 字节超总量 → 钳制到总量、封顶 99
        t.updateProgress(99, 2000L, 1000L, 4, 4, 0L);
        assertEquals(1000L, t.getDownloadedBytes());
        assertEquals(99, t.getProgress());
    }

    @Test
    void progressNeverRegresses() {
        DatasetImportTask t = task();
        t.updateProgress(null, 800L, 1000L, 3, 4, 200L);
        int first = t.getProgress();
        // 恢复后运行时从 0 重新上报 → 不得回退
        t.updateProgress(5, 100L, 1000L, 1, 4, 0L);
        assertTrue(t.getProgress() >= first);
        assertEquals(800L, t.getDownloadedBytes());
        assertEquals(200L, t.getReusedBytes());
    }

    @Test
    void fallbackToPayloadPercentWhenNoBytes() {
        DatasetImportTask t = task();
        t.updateProgress(42, null, null, null, null, null);
        assertEquals(42, t.getProgress());
    }

    @Test
    void reusedBytesMonotonic() {
        DatasetImportTask t = task();
        t.updateProgress(null, 500L, 1000L, 1, 2, 400L);
        t.updateProgress(null, 600L, 1000L, 2, 2, 100L);
        assertEquals(400L, t.getReusedBytes());
    }
}
