/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node;

import com.maas.node.infrastructure.manifest.YamlEngineCatalog;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 占位 digest 检测（ADR-0008：发布前必须替换全零 digest）。 */
class YamlEngineCatalogTest {

    @Test
    void detectsPlaceholderDigest() {
        assertTrue(YamlEngineCatalog.isPlaceholderDigest("vllm/x@sha256:" + "0".repeat(64)));
        assertFalse(YamlEngineCatalog.isPlaceholderDigest("vllm/x@sha256:" + "a".repeat(64)));
        assertFalse(YamlEngineCatalog.isPlaceholderDigest("vllm/x:latest"));
        assertFalse(YamlEngineCatalog.isPlaceholderDigest(null));
    }
}
