/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.vo.BaseImage;
import com.maas.image.domain.vo.CatalogEntry;
import com.maas.image.infrastructure.manifest.BaseImageManifestReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;

/** 基础镜像目录播种：从 catalog.lock.yaml 幂等导入（注册，不拉取）。 */
@Component
@Order(1)
public class BaseImageSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BaseImageSeeder.class);

    private final BaseImageRepository repository;
    private final BaseImageManifestReader reader;
    private final ImageMirrorService mirrorService;
    private final boolean strict;

    public BaseImageSeeder(BaseImageRepository repository, BaseImageManifestReader reader,
                           ImageMirrorService mirrorService,
                           @org.springframework.beans.factory.annotation.Value("${maas.image.catalog.strict:true}")
                           boolean strict) {
        this.repository = repository;
        this.reader = reader;
        this.mirrorService = mirrorService;
        this.strict = strict;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<CatalogEntry> entries = reader.read();
        if (entries.isEmpty()) {
            boolean dbEmpty = repository.page(0, 1, null, null).isEmpty();
            if (strict && dbEmpty) {
                throw new IllegalStateException("[IMAGE CATALOG] 目录清单为空且库内无基础镜像；"
                        + "请确认已挂载 /app/images（catalog.lock.yaml）或设置 MAAS_IMAGE_BASE_LOCK");
            }
            log.warn("[IMAGE CATALOG] 目录清单为空（sourceFound={} dbEmpty={}），跳过播种",
                    reader.lastSourceFound(), dbEmpty);
            return;
        }
        int inserted = 0;
        int updated = 0;
        int skipped = 0;
        for (CatalogEntry e : entries) {
            if (e.sourceRef() == null || e.sourceRef().isBlank()) {
                continue;
            }
            // 占位项（无 digest）不播种：base_image.digest NOT NULL，且无 digest 无意义
            if (e.digest() == null || e.digest().isBlank()) {
                skipped++;
                continue;
            }
            String repo = mirrorService.defaultTargetRepository(e.sourceRef(), e.category());
            String tag = tagOf(e.sourceRef());
            BaseImage existing = repository.findByName(e.name()).orElse(null);
            if (existing == null) {
                repository.save(new BaseImage(null, e.name(), blankToNull(e.digest()), repo, tag, e.sourceRef(),
                        null, e.sizeBytes(), e.description(), null, null, e.license(), null, null,
                        e.vendor(), e.accelerator(), "registered", e.category(), e.framework(), e.platform(),
                        e.recommended(), "registered", 0L, 0L, null, blankToNull(e.digest()), null, false,
                        null, OffsetDateTime.now(), OffsetDateTime.now(), false));
                inserted++;
            } else {
                String catalogDigest = blankToNull(e.digest());
                // 已本地化（mirrored/可用）的镜像：保留本地 digest，仅更新上游 locked_digest；
                // 未本地化时用目录 digest 作占位。
                boolean localized = "mirrored".equals(existing.pullStatus())
                        || Boolean.TRUE.equals(existing.localAvailable());
                String nextDigest = localized ? existing.digest()
                        : (catalogDigest != null ? catalogDigest : existing.digest());
                String nextLocked = catalogDigest != null ? catalogDigest : existing.lockedDigest();
                repository.update(new BaseImage(existing.id(), existing.name(),
                        nextDigest, repo, tag, e.sourceRef(),
                        existing.localRef(), e.sizeBytes() != null ? e.sizeBytes() : existing.sizeBytes(),
                        e.description(), existing.labelsJson(), existing.source(), e.license(), existing.lastUpdated(),
                        existing.platformsJson(), e.vendor(), e.accelerator(), existing.status(), e.category(),
                        e.framework(), e.platform(), e.recommended(), existing.pullStatus(),
                        existing.progressDoneBytes(), existing.progressTotalBytes(), null,
                        nextLocked,
                        existing.publishedAt(), existing.localAvailable(),
                        existing.scannedAt(), existing.createdAt(), OffsetDateTime.now(), existing.artifact()));
                updated++;
            }
        }
        log.info("[IMAGE CATALOG] seeded inserted={} updated={} skipped={} total={}", inserted, updated, skipped, entries.size());
    }

    private String tagOf(String sourceRef) {
        String ref = sourceRef.contains("@") ? sourceRef.substring(0, sourceRef.indexOf('@')) : sourceRef;
        int slash = ref.lastIndexOf('/');
        int colon = ref.lastIndexOf(':');
        return colon > slash ? ref.substring(colon + 1) : "latest";
    }

    private String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v;
    }
}
