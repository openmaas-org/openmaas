/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.minio;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** FilePreviewSupport 单测。 */
class FilePreviewSupportTest {

    @Test
    void sanitizeRejectsTraversal() {
        assertThrows(IllegalArgumentException.class, () -> FilePreviewSupport.sanitizeName("../secret"));
        assertThrows(IllegalArgumentException.class, () -> FilePreviewSupport.sanitizeName("a//b"));
        assertThrows(IllegalArgumentException.class, () -> FilePreviewSupport.sanitizeName(" "));
    }

    @Test
    void resolveKeyJoinsPrefix() {
        assertEquals("datasets/tenant-0/1/v1/data.jsonl",
                FilePreviewSupport.resolveKey("datasets/tenant-0/1/v1/", "data.jsonl"));
        assertEquals("a/b.json", FilePreviewSupport.resolveKey("a", "b.json"));
        assertEquals("b.json", FilePreviewSupport.resolveKey(null, "b.json"));
    }

    @Test
    void looksBinaryByExtensionAndContent() {
        assertTrue(FilePreviewSupport.looksBinary(new byte[0], "model.safetensors"));
        assertTrue(FilePreviewSupport.looksBinary(new byte[]{0x41, 0x00, 0x42}, "data.txt"));
        assertFalse(FilePreviewSupport.looksBinary("hello".getBytes(), "data.jsonl"));
    }
}
