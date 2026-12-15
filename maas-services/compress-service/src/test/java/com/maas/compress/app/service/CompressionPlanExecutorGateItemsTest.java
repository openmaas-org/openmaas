/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.app.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** GATE 必需门禁项解析测试。 */
class CompressionPlanExecutorGateItemsTest {

    @Test
    void parsesStringAndObjectCodes() {
        assertEquals(List.of("g0", "g1"), CompressionPlanExecutor.gateItemCodes(
                Map.of("gateItems", List.of("g0", Map.of("code", "g1")))));
        assertEquals(List.of("a", "b"), CompressionPlanExecutor.gateItemCodes(
                Map.of("gate_items", "a, b")));
    }
}
