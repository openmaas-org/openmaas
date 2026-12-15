/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.infrastructure.manifest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.node.app.port.EngineCatalog;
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

/**
 * 引擎清单加载器：启动时读取 engines.yaml 并做轻量结构校验（Jackson/字段必填）。
 *
 * <p>分层：infrastructure。清单缺失或非法时降级为空清单并记录日志，不阻断服务启动。</p>
 */
@Component
public class YamlEngineCatalog implements EngineCatalog {

    private static final Logger log = LoggerFactory.getLogger(YamlEngineCatalog.class);

    private final ObjectMapper objectMapper;
    private final String manifestPath;
    private volatile JsonNode root;

    public YamlEngineCatalog(ObjectMapper objectMapper,
                             @Value("${maas.node.engines-manifest:/app/engines/engines.yaml}")
                             String manifestPath) {
        this.objectMapper = objectMapper;
        this.manifestPath = manifestPath;
        load();
    }

    private void load() {
        Path path = Path.of(manifestPath);
        if (!Files.isRegularFile(path)) {
            log.warn("[ENGINE MANIFEST] not found: {}（引擎解析将返回空）", manifestPath);
            return;
        }
        try (InputStream in = Files.newInputStream(path)) {
            @SuppressWarnings("unchecked")
            Map<String, Object> data = new Yaml().load(in);
            JsonNode node = objectMapper.valueToTree(data);
            if (!validate(node)) {
                log.error("[ENGINE MANIFEST] invalid structure, engine resolution disabled: {}", manifestPath);
                return;
            }
            this.root = node;
            int placeholders = warnPlaceholders(node);
            log.info("[ENGINE MANIFEST] loaded {} engine(s) from {}{}",
                    node.path("engines").size(), manifestPath,
                    placeholders > 0 ? "（" + placeholders + " 处占位 digest，禁止用于生产）" : "");
        } catch (Exception ex) {  // noqa: BLE001 - 加载失败降级
            log.error("[ENGINE MANIFEST] load failed: {} ({})", manifestPath, ex.getMessage());
        }
    }

    /** 轻量结构校验：schema_version=1 且每个引擎具备必需字段。 */
    private boolean validate(JsonNode node) {
        if (node == null || !"1".equals(node.path("schema_version").asText())) {
            return false;
        }
        JsonNode engines = node.path("engines");
        if (!engines.isArray() || engines.isEmpty()) {
            return false;
        }
        for (JsonNode e : engines) {
            if (e.path("id").asText().isBlank() || e.path("display_name").asText().isBlank()
                    || !e.path("model_formats").isArray()
                    || !e.path("images").isObject()
                    || !e.path("launch").isObject()
                    || !e.path("support_level").isObject()) {
                log.error("[ENGINE MANIFEST] engine missing required fields: {}", e);
                return false;
            }
        }
        return true;
    }

    /** 是否为全零占位 digest（发布前必须替换，ADR-0008）。 */
    public static boolean isPlaceholderDigest(String image) {
        return image != null && image.matches(".*@sha256:0{64}");
    }

    /** 扫描并告警占位 digest，返回数量。 */
    private int warnPlaceholders(JsonNode node) {
        int count = 0;
        for (JsonNode engine : node.path("engines")) {
            var it = engine.path("images").fields();
            while (it.hasNext()) {
                var entry = it.next();
                String image = entry.getValue().path("image").asText("");
                if (isPlaceholderDigest(image)) {
                    count++;
                    log.warn("[ENGINE MANIFEST] placeholder digest: engine={} backend={} image={}",
                            engine.path("id").asText(), entry.getKey(), image);
                }
            }
        }
        return count;
    }

    @Override
    public List<JsonNode> engines() {
        JsonNode node = root;
        if (node == null) {
            return List.of();
        }
        JsonNode engines = node.path("engines");
        List<JsonNode> list = new ArrayList<>();
        engines.forEach(list::add);
        return list;
    }

    @Override
    public String schemaVersion() {
        JsonNode node = root;
        return node == null ? null : node.path("schema_version").asText(null);
    }
}
