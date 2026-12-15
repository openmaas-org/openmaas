/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.manifest;

import com.maas.image.domain.vo.CatalogEntry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.Yaml;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 基础镜像目录清单读取（catalog.lock.yaml 优先，回退 catalog.yaml）。 */
@Component
public class BaseImageManifestReader {

    private static final Logger log = LoggerFactory.getLogger(BaseImageManifestReader.class);

    private final String manifestPath;
    private final String lockPath;
    private volatile boolean lastSourceFound;

    public BaseImageManifestReader(
            @Value("${maas.image.base-images-manifest:/app/images/catalog.yaml}") String manifestPath,
            @Value("${maas.image.base-images-lock:/app/images/catalog.lock.yaml}") String lockPath) {
        this.manifestPath = manifestPath;
        this.lockPath = lockPath;
    }

    /** 最近一次 read 是否找到清单文件。 */
    public boolean lastSourceFound() {
        return lastSourceFound;
    }

    /** 读取目录（优先 lock）。 */
    public List<CatalogEntry> read() {
        Path path = Path.of(lockPath);
        if (!Files.isRegularFile(path)) {
            path = Path.of(manifestPath);
        }
        if (!Files.isRegularFile(path)) {
            lastSourceFound = false;
            log.warn("[IMAGE CATALOG] manifest not found: {} / {}", lockPath, manifestPath);
            return List.of();
        }
        lastSourceFound = true;
        try (var in = Files.newInputStream(path)) {
            Map<String, Object> root = new Yaml().load(in);
            List<Map<String, Object>> images = (List<Map<String, Object>>) root.getOrDefault("images", List.of());
            List<CatalogEntry> list = new ArrayList<>();
            for (Map<String, Object> img : images) {
                list.add(new CatalogEntry(
                        str(img, "name"),
                        str(img, "sourceRef"),
                        str(img, "digest"),
                        img.get("size_bytes") == null ? null : Long.valueOf(String.valueOf(img.get("size_bytes"))),
                        str(img, "description"),
                        str(img, "category"),
                        str(img, "vendor"),
                        str(img, "accelerator"),
                        str(img, "framework"),
                        str(img, "platform"),
                        Boolean.parseBoolean(String.valueOf(img.getOrDefault("recommended", false))),
                        str(img, "license")));
            }
            log.info("[IMAGE CATALOG] read {} base image(s) from {}", list.size(), path);
            return list;
        } catch (Exception ex) {  // noqa: BLE001
            log.error("[IMAGE CATALOG] read failed: {}", ex.getMessage());
            return List.of();
        }
    }

    private String str(Map<String, Object> m, String k) {
        Object v = m.get(k);
        return v == null ? null : String.valueOf(v);
    }
}
