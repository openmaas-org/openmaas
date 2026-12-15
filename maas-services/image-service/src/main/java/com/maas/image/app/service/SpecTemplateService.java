/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * 镜像规约模板库：读取 spec-templates 目录下的模板文件。
 *
 * <p>分层：app。模板为静态 JSON：{id,name,tier,tags,spec}。</p>
 */
@Service
public class SpecTemplateService {

    private static final Logger log = LoggerFactory.getLogger(SpecTemplateService.class);

    private final ObjectMapper objectMapper;
    private final String dir;

    private volatile List<Item> cache;
    private volatile long cacheAt;

    public SpecTemplateService(ObjectMapper objectMapper,
                               @Value("${maas.image.spec-templates:/app/images/spec-templates}") String dir) {
        this.objectMapper = objectMapper;
        this.dir = dir;
    }

    /** 列出模板（按 tier 排序）。 */
    public List<Item> list() {
        long now = System.currentTimeMillis();
        if (cache != null && now - cacheAt < 60_000) {
            return cache;
        }
        List<Item> items = new ArrayList<>();
        Path root = Path.of(dir);
        if (Files.isDirectory(root)) {
            try (Stream<Path> files = Files.list(root)) {
                files.filter(f -> f.getFileName().toString().endsWith(".json")).sorted().forEach(f -> {
                    try (InputStream in = Files.newInputStream(f)) {
                        JsonNode node = objectMapper.readTree(in);
                        items.add(new Item(
                                node.path("id").asText(f.getFileName().toString().replace(".json", "")),
                                node.path("name").asText(node.path("id").asText("")),
                                node.path("description").asText(null),
                                node.path("tier").asText("typical"),
                                node.path("tags").isArray() ? objectMapper.convertValue(node.path("tags"), List.class) : List.of(),
                                node.path("spec").toString()));
                    } catch (Exception ex) {  // noqa: BLE001
                        log.warn("[SPEC TEMPLATE] read failed {}: {}", f, ex.getMessage());
                    }
                });
            } catch (Exception ex) {  // noqa: BLE001
                log.warn("[SPEC TEMPLATE] list dir failed {}: {}", dir, ex.getMessage());
            }
        }
        items.sort(Comparator.comparing(Item::tier));
        cache = items;
        cacheAt = now;
        return items;
    }

    /**
     * 模板项。
     *
     * @param id          标识
     * @param name        名称
     * @param description 说明
     * @param tier        minimal|typical|full
     * @param tags        标签
     * @param specJson    ImageSpec JSON
     */
    public record Item(String id, String name, String description, String tier,
                       List<String> tags, String specJson) {
    }
}
