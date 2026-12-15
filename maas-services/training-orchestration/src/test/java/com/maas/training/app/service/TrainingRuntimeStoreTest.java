/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** 实时指标点：按 step 去重/合并，缺失 step 时使用合成序号。 */
class TrainingRuntimeStoreTest {

    @Test
    void sameStepMergesInsteadOfDuplicating() {
        TrainingRuntimeStore store = new TrainingRuntimeStore();
        store.onProgress("t1", "train", 20, 10L, 100L, Map.of("loss", 1.0));
        store.onProgress("t1", "train", 21, 10L, 100L, Map.of("learningRate", 1e-4));

        var points = store.snapshot("t1").orElseThrow().points();
        assertEquals(1, points.size());
        assertEquals(1.0, points.get(0).loss());
        assertEquals(1e-4, points.get(0).learningRate());
        assertEquals(10L, points.get(0).step());
    }

    @Test
    void missingStepUsesDistinctSyntheticKeys() {
        TrainingRuntimeStore store = new TrainingRuntimeStore();
        store.onProgress("t2", "train", 10, null, null, Map.of("loss", 2.0));
        store.onProgress("t2", "train", 20, null, null, Map.of("loss", 1.5));

        var points = store.snapshot("t2").orElseThrow().points();
        assertEquals(2, points.size());
        assertEquals(1L, points.get(0).step());
        assertEquals(2L, points.get(1).step());
        assertNotNull(points.get(1).loss());
    }
}
