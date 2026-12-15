/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.repository.ImageArtifactRepository;
import com.maas.image.domain.vo.BaseImage;
import com.maas.image.domain.vo.ImageArtifactView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 可引用镜像目录：聚合基础镜像、构建产物、组件镜像、平台 flavor，供规约编辑器选择引用。
 *
 * <p>分层：app。所有镜像仅返回引用与元数据，不做拉取。</p>
 */
@Service
public class ReferenceCatalogService {

    private static final Logger log = LoggerFactory.getLogger(ReferenceCatalogService.class);

    private final BaseImageRepository baseImageRepository;
    private final ImageArtifactRepository artifactRepository;
    private final String componentCatalogPath;
    private final String flavorPrefix;

    public ReferenceCatalogService(BaseImageRepository baseImageRepository,
                                   ImageArtifactRepository artifactRepository,
                                   @Value("${maas.image.component-catalog:/app/images/components.yaml}") String componentCatalogPath,
                                   @Value("${maas.image.flavor-prefix:maas/flavor}") String flavorPrefix) {
        this.baseImageRepository = baseImageRepository;
        this.artifactRepository = artifactRepository;
        this.componentCatalogPath = componentCatalogPath;
        this.flavorPrefix = flavorPrefix;
    }

    /** 目录项。 */
    public record Item(String kind, String name, String ref, String digest, List<String> platforms,
                       String vendor, String accelerator, String category, boolean recommended) {
    }

    /** 聚合目录。 */
    public List<Item> list() {
        List<Item> items = new ArrayList<>();
        for (BaseImage b : baseImageRepository.page(0, 300, null, null)) {
            String kind = ("inference".equals(b.category()) || "engine".equals(b.category())) ? "engine" : "base";
            String required = "engine".equals(kind) ? "public/engine/" : "public/base/";
            // 仅提供规范化本地引用，旧路径/异常命名待迁移
            if (b.repository() == null || !b.repository().startsWith(required)) {
                continue;
            }
            String ref = b.repository() == null ? null
                    : (b.tag() == null || b.tag().isBlank() ? b.repository() : b.repository() + ":" + b.tag());
            items.add(new Item(kind, b.name(), ref, b.digest(), splitPlatforms(b.platformsJson()),
                    b.vendor(), b.accelerator(), b.category(), b.recommended()));
        }
        try {
            for (ImageArtifactView a : artifactRepository.page(1, 200).records()) {
                items.add(new Item("artifact", a.repository(), a.repository(), a.digest(),
                        List.of(), null, null, "artifact", false));
            }
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[REFERENCE CATALOG] artifacts failed: {}", ex.getMessage());
        }
        items.addAll(flavors());
        items.addAll(components());
        return items;
    }

    private List<Item> flavors() {
        List<Item> list = new ArrayList<>();
        for (String f : List.of("cpu", "cuda", "rocm", "amd", "intel")) {
            list.add(new Item("flavor", f, flavorPrefix + "/" + f + ":latest", null,
                    List.of("linux/amd64", "linux/arm64"),
                    "cpu", "none", "flavor", false));
        }
        return list;
    }

    @SuppressWarnings("unchecked")
    private List<Item> components() {
        List<Item> list = new ArrayList<>();
        Path path = Path.of(componentCatalogPath);
        if (!Files.isRegularFile(path)) {
            return list;
        }
        try (InputStream in = Files.newInputStream(path)) {
            Map<String, Object> root = new Yaml().load(in);
            Object comps = root == null ? null : root.get("components");
            if (!(comps instanceof List<?> rows)) {
                return list;
            }
            for (Object row : rows) {
                if (!(row instanceof Map<?, ?> c)) {
                    continue;
                }
                String repo = String.valueOf(c.get("repository"));
                String tag = c.get("defaultTag") == null ? "latest" : String.valueOf(c.get("defaultTag"));
                list.add(new Item("component", String.valueOf(c.get("role")),
                        repo + ":" + tag, null, List.of(), null, null, "component", false));
            }
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[REFERENCE CATALOG] components failed: {}", ex.getMessage());
        }
        return list;
    }

    private List<String> splitPlatforms(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        String s = json.replaceAll("[\\[\\]\"\\s]", "");
        if (s.isBlank()) {
            return List.of();
        }
        return List.of(s.split(","));
    }
}
