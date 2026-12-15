/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.service;

import com.maas.node.app.port.RegistryClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 组件镜像目录：读取 components.yaml（role→仓库/默认 tag/中英文名）+ registry tags 聚合可用版本。
 *
 * <p>分层：app。registry tags 为部署可用版本的权威来源；构建产物（ImageArtifact）推送到同一 registry，
 * 因此其 tag 亦会出现在此。不可达时回退默认 tag。</p>
 */
@Service
public class ComponentCatalogService {

    private static final Logger log = LoggerFactory.getLogger(ComponentCatalogService.class);

    private final RegistryClient registryClient;
    private final String catalogPath;

    private volatile List<Map<String, Object>> config;
    private volatile long configLoadedAt;
    private volatile String cacheRegistry;
    private volatile List<Item> cache;
    private volatile long cacheAt;
    private volatile List<Map<String, Object>> groupConfig;
    private volatile long groupConfigLoadedAt;

    public ComponentCatalogService(RegistryClient registryClient,
                                   @Value("${maas.node.component-catalog:/app/images/components.yaml}") String catalogPath) {
        this.registryClient = registryClient;
        this.catalogPath = catalogPath;
    }

    /**
     * 读取目录并聚合版本。
     *
     * @param registry registry 主机（host[:port]），可为空（则仅默认 tag）
     * @return 目录项
     */
    public List<Item> catalog(String registry) {
        long now = System.currentTimeMillis();
        if (cache != null && now - cacheAt < 60_000
                && java.util.Objects.equals(cacheRegistry, registry)) {
            return cache;
        }
        List<Item> items = new ArrayList<>();
        for (Map<String, Object> c : config()) {
            String role = str(c.get("role"));
            String repository = str(c.get("repository"));
            String defaultTag = str(c.get("defaultTag"));
            String full = registry == null || registry.isBlank() ? repository : registry + "/" + repository;
            Set<String> tags = new LinkedHashSet<>(registryClient.listTags(registry, repository));
            if (tags.isEmpty() && defaultTag != null) {
                tags.add(defaultTag);
            }
            List<String> versions = new ArrayList<>(tags);
            versions.sort(Comparator.reverseOrder());
            if (defaultTag != null && versions.remove(defaultTag)) {
                versions.add(0, defaultTag);
            }
            boolean required = Boolean.parseBoolean(String.valueOf(c.getOrDefault("required", "false")));
            items.add(new Item(role, str(c.get("nameZh")), str(c.get("nameEn")), str(c.get("alias")),
                    full, defaultTag, versions, str(c.get("description")), required));
        }
        cache = items;
        cacheRegistry = registry;
        cacheAt = now;
        return items;
    }

    /** 全量角色目录（不查询 registry，供筛选/展示使用）。 */
    public List<RoleItem> roles() {
        Map<String, Group> groups = groups();
        List<RoleItem> items = new ArrayList<>();
        for (Map<String, Object> c : config()) {
            Object rawAliases = c.get("deprecatedAliases");
            List<String> aliases = new ArrayList<>();
            if (rawAliases instanceof List<?> list) {
                for (Object alias : list) {
                    if (alias != null && !String.valueOf(alias).isBlank()) {
                        aliases.add(String.valueOf(alias));
                    }
                }
            }
            String groupCode = str(c.get("group"));
            if (groupCode == null || groupCode.isBlank()) groupCode = "other";
            Group group = groups.getOrDefault(groupCode,
                    new Group("other", "未登记/其他", "Unregistered / Other", 900));
            items.add(new RoleItem(str(c.get("role")), str(c.get("nameZh")), str(c.get("nameEn")),
                    str(c.get("alias")), str(c.get("description")),
                    Boolean.parseBoolean(String.valueOf(c.getOrDefault("required", "false"))),
                    List.copyOf(aliases), groupCode, group.nameZh(), group.nameEn(), group.order(),
                    intValue(c.get("order"), 999)));
        }
        items.sort(Comparator.comparingInt(RoleItem::groupOrder)
                .thenComparingInt(RoleItem::order)
                .thenComparing(RoleItem::role));
        return items;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Group> groups() {
        long now = System.currentTimeMillis();
        if (groupConfig != null && now - groupConfigLoadedAt < 60_000) {
            return groupConfig.stream().collect(java.util.stream.Collectors.toMap(
                    g -> str(g.get("code")), g -> new Group(str(g.get("code")),
                            str(g.get("nameZh")), str(g.get("nameEn")),
                            intValue(g.get("order"), 900)), (a, b) -> a));
        }
        try (InputStream in = Files.newInputStream(Path.of(catalogPath))) {
            Map<String, Object> root = new Yaml().load(in);
            Object list = root == null ? null : root.get("groups");
            groupConfig = list instanceof List ? (List<Map<String, Object>>) list : List.of();
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[COMPONENT CATALOG] read groups failed {}: {}", catalogPath, ex.getMessage());
            groupConfig = List.of();
        }
        groupConfigLoadedAt = now;
        return groupConfig.stream().collect(java.util.stream.Collectors.toMap(
                g -> str(g.get("code")), g -> new Group(str(g.get("code")),
                        str(g.get("nameZh")), str(g.get("nameEn")),
                        intValue(g.get("order"), 900)), (a, b) -> a));
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> config() {
        long now = System.currentTimeMillis();
        if (config != null && now - configLoadedAt < 60_000) {
            return config;
        }
        try (InputStream in = Files.newInputStream(Path.of(catalogPath))) {
            Map<String, Object> root = new Yaml().load(in);
            Object list = root == null ? null : root.get("components");
            config = list instanceof List ? (List<Map<String, Object>>) list : List.of();
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[COMPONENT CATALOG] read failed {}: {}", catalogPath, ex.getMessage());
            config = List.of();
        }
        configLoadedAt = now;
        return config;
    }

    private String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private int intValue(Object value, int fallback) {
        try {
            return value == null ? fallback : Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    /** 角色分组元数据。 */
    public record Group(String code, String nameZh, String nameEn, int order) {
    }

    /** 角色元数据（用于筛选/展示，不包含 registry 版本）。 */
    public record RoleItem(String role, String nameZh, String nameEn, String alias,
                           String description, boolean required, List<String> deprecatedAliases,
                           String groupCode, String groupNameZh, String groupNameEn,
                           int groupOrder, int order) {
    }

    /**
     * 目录项。
     *
     * @param role        角色
     * @param nameZh      中文名
     * @param nameEn      英文名
     * @param alias       实例名简写
     * @param repository  本地仓全路径
     * @param defaultTag  默认版本
     * @param versions    可用版本
     * @param description 说明
     * @param required    是否内置必装（节点缺该角色时自动补部署）
     */
    public record Item(String role, String nameZh, String nameEn, String alias, String repository,
                       String defaultTag, List<String> versions, String description, boolean required) {
    }
}
