/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 上传会话清理单测。 */
class UploadSessionCleanerTest {

    @Test
    void removesOnlyExpiredSessionFiles(@TempDir Path dir) throws Exception {
        Path stale = dir.resolve("maas-upload-sha256_aaa.json");
        Path fresh = dir.resolve("maas-upload-sha256_bbb.json");
        Path other = dir.resolve("keep.txt");
        Path stalePart = dir.resolve("maas-dl-abc.part");
        Files.writeString(stale, "{}");
        Files.writeString(fresh, "{}");
        Files.writeString(other, "x");
        Files.writeString(stalePart, "data");
        Files.setLastModifiedTime(stale, FileTime.from(Instant.now().minus(48, ChronoUnit.HOURS)));
        Files.setLastModifiedTime(fresh, FileTime.from(Instant.now()));
        Files.setLastModifiedTime(stalePart, FileTime.from(Instant.now().minus(48, ChronoUnit.HOURS)));

        new UploadSessionCleaner(dir.toString(), 24).clean();

        assertFalse(Files.exists(stale), "过期会话应被删除");
        assertFalse(Files.exists(stalePart), "过期下载分片应被删除");
        assertTrue(Files.exists(fresh), "未过期会话应保留");
        assertTrue(Files.exists(other), "非会话文件不应删除");
    }

    @Test
    void blankDirNoop() {
        new UploadSessionCleaner("", 24).clean();
        new UploadSessionCleaner(null, 24).clean();
    }
}
