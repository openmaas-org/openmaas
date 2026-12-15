/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.infrastructure.manifest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.training.app.port.TrainerCatalog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 训练配方清单加载（trainers.yaml）。分层：infrastructure。 */
@Component
public class YamlTrainerCatalog implements TrainerCatalog {

    private static final Logger log = LoggerFactory.getLogger(YamlTrainerCatalog.class);

    private final ObjectMapper objectMapper;
    private final String manifestPath;
    private volatile JsonNode root;

    public YamlTrainerCatalog(ObjectMapper objectMapper,
                              @Value("${maas.training.trainers-manifest:/app/trainers/trainers.yaml}")
                              String manifestPath) {
        this.objectMapper = objectMapper;
        this.manifestPath = manifestPath;
        load();
    }

    private void load() {
        Path path = Path.of(manifestPath);
        if (!Files.isRegularFile(path)) {
            log.warn("[TRAINER MANIFEST] not found: {}", manifestPath);
            return;
        }
        try (InputStream in = Files.newInputStream(path)) {
            @SuppressWarnings("unchecked")
            Map<String, Object> data = new Yaml().load(in);
            JsonNode node = objectMapper.valueToTree(data);
            if (!"1".equals(node.path("schema_version").asText())) {
                log.error("[TRAINER MANIFEST] invalid schema_version: {}", manifestPath);
                return;
            }
            this.root = node;
            log.info("[TRAINER MANIFEST] loaded {} trainer(s) from {}",
                    node.path("trainers").size(), manifestPath);
        } catch (Exception ex) {  // noqa: BLE001
            log.error("[TRAINER MANIFEST] load failed: {}", ex.getMessage());
        }
    }

    @Override
    public List<JsonNode> trainers() {
        JsonNode node = root;
        if (node == null) {
            return List.of();
        }
        List<JsonNode> list = new ArrayList<>();
        node.path("trainers").forEach(list::add);
        return list;
    }

    @Override
    public JsonNode runtimeImages() {
        JsonNode node = root;
        return node == null ? objectMapper.createObjectNode() : node.path("runtime_images");
    }
}
