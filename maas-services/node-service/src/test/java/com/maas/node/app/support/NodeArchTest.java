/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.support;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 架构归一化与平台匹配。 */
class NodeArchTest {

    @Test
    void normalize() {
        assertEquals("amd64", NodeArch.normalize("x86_64"));
        assertEquals("arm64", NodeArch.normalize("aarch64"));
        assertEquals("arm", NodeArch.normalize("armv7l"));
        assertEquals("ppc64le", NodeArch.normalize("ppc64le"));
    }

    @Test
    void supported() {
        assertTrue(NodeArch.supported(List.of("linux/amd64", "linux/arm64/v8"), "arm64"));
        assertTrue(NodeArch.supported(List.of("linux/amd64"), "amd64"));
        assertFalse(NodeArch.supported(List.of("linux/amd64"), "arm64"));
    }
}
