/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.rpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 上传续传会话存储：按 registry|repo|digest 隔离。 */
class UploadSessionStoreTest {

    @Test
    void keyIsIsolatedByRegistryRepoDigest(@TempDir Path dir) {
        UploadSessionStore store = new UploadSessionStore(dir.toString());
        store.save("http://a:5000", "public/base/os/x", "sha256:d", "/u/1", 100);

        assertTrue(store.load("http://a:5000", "public/base/os/x", "sha256:d").isPresent(), "同键应命中");
        assertTrue(store.load("http://b:5000", "public/base/os/x", "sha256:d").isEmpty(), "不同 registry 不命中");
        assertTrue(store.load("http://a:5000", "public/base/os/y", "sha256:d").isEmpty(), "不同 repo 不命中");
        assertTrue(store.load("http://a:5000", "public/base/os/x", "sha256:e").isEmpty(), "不同 digest 不命中");

        assertNotEquals(UploadSessionStore.hash("http://a:5000", "r", "sha256:d"),
                UploadSessionStore.hash("http://a:5000", "r2", "sha256:d"));
    }

    @Test
    void saveLoadClearRoundTrip(@TempDir Path dir) {
        UploadSessionStore store = new UploadSessionStore(dir.toString());
        store.save("http://a:5000", "r", "sha256:d", "/u/9", 2048L);
        UploadSessionStore.Session s = store.load("http://a:5000", "r", "sha256:d").orElseThrow();
        assertEquals("/u/9", s.location());
        assertEquals(2048L, s.offset());
        assertEquals("r", s.repository());

        store.clear("http://a:5000", "r", "sha256:d");
        assertFalse(store.load("http://a:5000", "r", "sha256:d").isPresent(), "清除后应不存在");
    }
}
