/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 规约依赖解析（ADR-0012 F7）：baseImage(+digest) 与显式 dependsOn。
 *
 * <p>依赖锁定为具体 digest（若有），用于构建计划固定。</p>
 */
@Component
public class SpecDependencies {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * 解析依赖。
     *
     * @param specJson 规约
     * @return 依赖（baseImage 为本地规范化引用，dependsOn 为显式仓库列表）
     */
    public Deps extract(String specJson) {
        if (specJson == null || specJson.isBlank()) {
            return new Deps(null, null, null, List.of(), null, null, null);
        }
        try {
            JsonNode root = MAPPER.readTree(specJson);
            JsonNode spec = root.has("spec") ? root.path("spec") : root;
            String baseImage = text(spec, "baseImage");
            String baseDigest = text(spec, "baseImageDigest");
            List<String> dependsOn = new ArrayList<>();
            JsonNode dep = spec.path("build").path("dependsOn");
            if (dep.isArray()) {
                for (JsonNode d : dep) {
                    if (d.isTextual() && !d.asText().isBlank()) {
                        dependsOn.add(d.asText());
                    }
                }
            }
            String repo = repositoryOf(baseImage);
            String tag = tagOf(baseImage);
            JsonNode out = spec.path("output");
            String ns = out.path("namespace").asText("");
            String outRepo = out.path("repository").asText("");
            String outputRepository = outRepo.isBlank() ? null
                    : (ns.isBlank() ? outRepo : ns + "/" + outRepo);
            String origin = text(spec, "baseImageOrigin");
            if (origin == null || origin.isBlank()) {
                origin = inferOrigin(baseImage);
            }
            return new Deps(baseImage, repo, baseDigest, dependsOn, tag, outputRepository, origin.toLowerCase());
        } catch (Exception ex) {  // noqa: BLE001
            return new Deps(null, null, null, List.of(), null, null, null);
        }
    }

    /**
     * 重写 spec 的 baseImageDigest（保持其余字段不变）。
     *
     * @param specJson 规约 JSON
     * @param digest   目标摘要
     * @return 重写后的 JSON（解析失败原样返回）
     */
    public static String withBaseDigest(String specJson, String digest) {
        if (specJson == null || specJson.isBlank() || digest == null || digest.isBlank()) {
            return specJson;
        }
        try {
            JsonNode root = MAPPER.readTree(specJson);
            if (!(root instanceof com.fasterxml.jackson.databind.node.ObjectNode rootObj)) {
                return specJson;
            }
            JsonNode spec = rootObj.path("spec");
            if (spec instanceof com.fasterxml.jackson.databind.node.ObjectNode specObj) {
                specObj.put("baseImageDigest", digest);
            } else {
                rootObj.put("baseImageDigest", digest);
            }
            return MAPPER.writeValueAsString(rootObj);
        } catch (Exception ex) {  // noqa: BLE001
            return specJson;
        }
    }

    /** 去 tag/digest 的仓库路径（保留 registry 前缀）。 */
    static String repositoryOf(String ref) {
        if (ref == null) {
            return null;
        }
        String noDigest = stripDigest(ref);
        int slash = noDigest.lastIndexOf('/');
        int colon = noDigest.lastIndexOf(':');
        return colon > slash ? noDigest.substring(0, colon) : noDigest;
    }

    /** tag（无则 latest；digest 引用返回 null）。 */
    static String tagOf(String ref) {
        if (ref == null) {
            return null;
        }
        if (ref.contains("@sha256:")) {
            return null;   // digest 引用无 tag
        }
        int slash = ref.lastIndexOf('/');
        int colon = ref.lastIndexOf(':');
        return colon > slash ? ref.substring(colon + 1) : "latest";
    }

    /** 去掉 `@sha256:...` 摘要后缀（无则原样）。 */
    static String stripDigest(String ref) {
        int at = ref.indexOf('@');
        return at > 0 ? ref.substring(0, at) : ref;
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isTextual() && !v.asText().isBlank() ? v.asText() : null;
    }

    /**
     * 依赖信息。
     *
     * @param baseImage 本地规范化引用
     * @param repository 仓库路径（去 tag）
     * @param digest    锁定摘要（可空）
     * @param dependsOn 显式依赖仓库列表
     * @param tag       tag
     * @param outputRepository 本任务产物仓库（用于构建间依赖）
     */
    public record Deps(String baseImage, String repository, String digest, List<String> dependsOn, String tag,
                       String outputRepository, String origin) {
        /** 是否有依赖。 */
        public boolean has() {
            return (repository != null) || !dependsOn.isEmpty();
        }
    }

    /** 未声明 baseImageOrigin 时的启发式推断（与构建器一致）。 */
    public static String inferOrigin(String ref) {
        if (ref == null || ref.isBlank()) {
            return "local";
        }
        if (ref.contains("/")) {
            String first = ref.substring(0, ref.indexOf('/'));
            if (first.contains(".") || first.contains(":") || "localhost".equals(first)) {
                return "public";
            }
        } else if (ref.contains(".") || ref.contains(":")) {
            return "public";
        }
        return "local";
    }
}
