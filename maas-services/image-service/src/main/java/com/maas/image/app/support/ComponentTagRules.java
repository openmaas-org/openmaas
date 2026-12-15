/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.maas.image.domain.vo.ImageComponent;
import com.maas.image.domain.vo.ImageFeature;
import com.maas.image.domain.vo.ImageLayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.Yaml;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 构件标签规则（deploy/images/component-tags.yaml）：抽取 AI 相关特征。 */
@Component
public class ComponentTagRules {

    private static final Logger log = LoggerFactory.getLogger(ComponentTagRules.class);

    private static final Pattern VERSION = Pattern.compile("[0-9][A-Za-z0-9_.+\\-]*");
    private static final Pattern INSTALL = Pattern.compile("(?i)(?:pip3?|conda|uv|apt-get)\\s+install");
    private static final Pattern PKG = Pattern.compile("([A-Za-z0-9_.\\-]+)==([0-9][A-Za-z0-9_.+\\-]*)");

    private final List<Rule> rules;

    public ComponentTagRules(@Value("${maas.image.component-tags:/app/images/component-tags.yaml}") String path) {
        this.rules = load(path);
    }

    /** 从构件抽取特征（去重）。 */
    public List<ImageFeature> extract(Long profileId, List<ImageComponent> components) {
        Map<String, ImageFeature> result = new LinkedHashMap<>();
        for (ImageComponent c : components) {
            for (Rule r : rules) {
                Matcher m = r.name() == null ? null
                        : (c.name() == null ? null : r.name().matcher(c.name()));
                boolean hit = (r.purlPrefix() != null && c.purl() != null && c.purl().startsWith(r.purlPrefix()))
                        || (m != null && m.matches());
                if (!hit) {
                    continue;
                }
                String value = r.value() == null ? c.version() : interpolate(r.value(), m, c);
                if (value != null) {
                    result.putIfAbsent(r.key() + "=" + value,
                            new ImageFeature(null, profileId, r.key(), value, r.kind(), c.ecosystem()));
                }
                if (r.role() != null) {
                    result.putIfAbsent("role=" + r.role(),
                            new ImageFeature(null, profileId, "role", r.role(), "role", c.ecosystem()));
                }
                if (r.accelerator() != null) {
                    result.putIfAbsent("accelerator=" + r.accelerator(),
                            new ImageFeature(null, profileId, "accelerator", r.accelerator(), "accelerator", c.ecosystem()));
                }
            }
        }
        return new ArrayList<>(result.values());
    }

    /**
     * 从镜像结构（config Env/Labels + 分层历史命令）抽取特征。
     *
     * <p>将 Env/历史中的 pip/conda 安装项合成构件后复用规则匹配，得到如 deepspeed=0.4.1。</p>
     */
    public List<ImageFeature> extractFromStructure(Long profileId, JsonNode config, List<ImageLayer> layers) {
        Map<String, ImageFeature> out = new LinkedHashMap<>();
        JsonNode env = config == null ? null : config.path("config").path("Env");
        if (env != null && env.isArray()) {
            for (JsonNode e : env) {
                String kv = e.asText("");
                int i = kv.indexOf('=');
                if (i <= 0) {
                    continue;
                }
                String v = kv.substring(i + 1);
                if (!VERSION.matcher(v).matches()) {
                    continue;
                }
                String candidate = kv.substring(0, i).toLowerCase().replaceAll("_version$", "");
                for (Rule r : rules) {
                    if (r.key() != null && r.key().equalsIgnoreCase(candidate)) {
                        out.putIfAbsent(r.key() + "=" + v, new ImageFeature(null, profileId, r.key(), v,
                                r.kind(), "env"));
                        if (r.role() != null) {
                            out.putIfAbsent("role=" + r.role(), new ImageFeature(null, profileId, "role",
                                    r.role(), "role", "env"));
                        }
                        if (r.accelerator() != null) {
                            out.putIfAbsent("accelerator=" + r.accelerator(), new ImageFeature(null, profileId,
                                    "accelerator", r.accelerator(), "accelerator", "env"));
                        }
                    }
                }
            }
        }
        List<ImageComponent> comps = new ArrayList<>();
        if (layers != null) {
            for (ImageLayer l : layers) {
                if (l.createdBy() == null || !INSTALL.matcher(l.createdBy()).find()) {
                    continue;
                }
                Matcher pkg = PKG.matcher(l.createdBy());
                while (pkg.find()) {
                    comps.add(component(profileId, pkg.group(1), pkg.group(2)));
                }
            }
        }
        for (ImageFeature f : extract(profileId, comps)) {
            out.putIfAbsent(f.key() + "=" + f.value(), f);
        }
        return new ArrayList<>(out.values());
    }

    private ImageComponent component(Long profileId, String name, String version) {
        String purl = "pkg:pypi/" + name;
        return new ImageComponent(null, profileId, name, version, "library", null, purl, "pypi", "python", "language");
    }

    private String interpolate(String template, Matcher m, ImageComponent c) {
        if ("version".equals(template)) {
            return c.version();
        }
        String out = template;
        if (m != null) {
            for (int i = 1; i <= m.groupCount(); i++) {
                out = out.replace("${" + i + "}", m.group(i) == null ? "" : m.group(i));
            }
        }
        return out.isBlank() ? c.version() : out;
    }

    @SuppressWarnings("unchecked")
    private List<Rule> load(String path) {
        Path p = Path.of(path);
        if (!Files.isRegularFile(p)) {
            log.warn("[IMAGE TAGS] rules not found: {}", path);
            return List.of();
        }
        try (var in = Files.newInputStream(p)) {
            Map<String, Object> root = new Yaml().load(in);
            List<Map<String, Object>> list = (List<Map<String, Object>>) root.getOrDefault("rules", List.of());
            List<Rule> out = new ArrayList<>();
            for (Map<String, Object> m : list) {
                out.add(new Rule(
                        str(m.get("key")),
                        str(m.get("purlPrefix")),
                        m.get("nameRegex") == null ? null : Pattern.compile(str(m.get("nameRegex")), Pattern.CASE_INSENSITIVE),
                        str(m.get("value")),
                        str(m.get("kind")),
                        str(m.get("role")),
                        str(m.get("accelerator"))));
            }
            log.info("[IMAGE TAGS] loaded {} rule(s)", out.size());
            return out;
        } catch (Exception ex) {  // noqa: BLE001
            log.error("[IMAGE TAGS] load failed: {}", ex.getMessage());
            return List.of();
        }
    }

    private String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    private record Rule(String key, String purlPrefix, Pattern name, String value, String kind,
                        String role, String accelerator) {
    }
}
