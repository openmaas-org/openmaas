/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.compress.adapter.web.dto.CompressionPlanCreateRequest;
import com.maas.compress.adapter.web.dto.CompressionPlanPreflightResponse;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

/** 画布预检服务测试。 */
class CompressionPlanPreflightServiceTest {

    private final CompressionPlanCompiler compiler = mock(CompressionPlanCompiler.class);
    private final CompressJobCommandService commandService = mock(CompressJobCommandService.class);
    private final CompressionPlanPreflightService service =
            new CompressionPlanPreflightService(compiler, commandService);

    @Test
    void workerOfflineMapsToStepKey() {
        doThrow(new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE, "worker offline"))
                .when(commandService).assertCompressorsOnline(List.of("awq"));
        CompressionPlanCreateRequest request = new CompressionPlanCreateRequest(
                "p", "canvas", null, 1L, 2L,
                List.of(new CompressionPlanCreateRequest.Step("root", "TRANSFORM", "awq",
                        "root", Map.of())));

        CompressionPlanPreflightResponse result = service.preflight(request);

        assertTrue(result.valid());
        assertEquals(1, result.issues().size());
        assertEquals("WORKER_UNAVAILABLE", result.issues().get(0).code());
        assertEquals("warning", result.issues().get(0).severity());
        assertEquals("root", result.issues().get(0).stepKey());
    }
}
