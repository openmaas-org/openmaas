/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 旧仓库推断测试。 */
class BaseImageRelocateLegacyTest {

    @Test
    void legacyRepositoryFromSourceRef() {
        assertEquals("maas/base/python", BaseImageRelocateService.legacyRepository("docker.io/library/python:3.12-slim"));
        assertEquals("maas/base/busybox", BaseImageRelocateService.legacyRepository("docker.io/library/busybox@sha256:abc"));
        assertEquals("maas/base/ollama", BaseImageRelocateService.legacyRepository("ollama/ollama:latest"));
    }
}
