/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 分块上传/下载临时文件清理：删除超过 TTL 的续传会话（.json）与下载分片（.part）。 */
@Component
public class UploadSessionCleaner {

    private static final Logger log = LoggerFactory.getLogger(UploadSessionCleaner.class);

    private final String sessionDir;
    private final int ttlHours;

    public UploadSessionCleaner(@Value("${maas.image.upload.session-dir:}") String sessionDir,
                                @Value("${maas.image.upload.session-ttl-hours:24}") int ttlHours) {
        this.sessionDir = sessionDir;
        this.ttlHours = ttlHours;
    }

    /** 周期清理（默认每小时）。 */
    @Scheduled(fixedDelayString = "${maas.image.upload.session-clean-interval-ms:3600000}")
    public void clean() {
        if (sessionDir == null || sessionDir.isBlank()) {
            return;
        }
        Path base = Path.of(sessionDir);
        if (!Files.isDirectory(base)) {
            return;
        }
        Instant cutoff = Instant.now().minus(ttlHours, ChronoUnit.HOURS);
        int removed = 0;
        try (var stream = Files.list(base)) {
            for (Path f : stream.toList()) {
                String name = f.getFileName().toString();
                boolean session = name.startsWith("maas-upload-") && name.endsWith(".json");
                boolean part = name.startsWith("maas-dl-") && name.endsWith(".part");
                if (!session && !part) {
                    continue;
                }
                try {
                    if (Files.getLastModifiedTime(f).toInstant().isBefore(cutoff)) {
                        Files.deleteIfExists(f);
                        removed++;
                    }
                } catch (Exception ignored) {  // noqa: BLE001
                    // 并发删除/占用忽略
                }
            }
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[IMAGE UPLOAD] session clean failed dir={}: {}", sessionDir, ex.getMessage());
            return;
        }
        if (removed > 0) {
            log.info("[IMAGE UPLOAD] cleaned {} stale upload session(s) dir={}", removed, sessionDir);
        }
    }
}
