/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.domain.repository.BlobUploadSessionRepository;
import java.time.OffsetDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** blob 上传会话 TTL 清理（异常中断留下的会话）。 */
@Component
public class BlobUploadSessionCleaner {

    private static final Logger log = LoggerFactory.getLogger(BlobUploadSessionCleaner.class);

    private final BlobUploadSessionRepository repository;
    private final int ttlHours;

    public BlobUploadSessionCleaner(BlobUploadSessionRepository repository,
                                    @Value("${maas.image.blob-session-ttl-hours:24}") int ttlHours) {
        this.repository = repository;
        this.ttlHours = ttlHours;
    }

    /** 周期清理（默认每小时）。 */
    @Scheduled(fixedDelayString = "${maas.image.blob-session-clean-interval-ms:3600000}")
    public void clean() {
        int n = repository.deleteOlderThan(OffsetDateTime.now().minusHours(ttlHours));
        if (n > 0) {
            log.info("[IMAGE UPLOAD] cleaned {} stale blob upload session(s)", n);
        }
    }
}
