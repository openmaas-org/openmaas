/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.image.app.port.BaseImageCatalog;
import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.vo.BaseImage;
import com.maas.image.domain.vo.BaseImageCatalogItem;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 基础镜像目录：DB 为源。 */
@Component
public class DbBaseImageCatalog implements BaseImageCatalog {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final BaseImageRepository repository;

    public DbBaseImageCatalog(BaseImageRepository repository) {
        this.repository = repository;
    }

    @Override
    public List<BaseImageCatalogItem> list() {
        return repository.page(0, 1000, null, null).stream().map(this::toItem).toList();
    }

    @Override
    public Optional<BaseImageCatalogItem> findByName(String name) {
        return repository.findByName(name).map(this::toItem);
    }

    private BaseImageCatalogItem toItem(BaseImage b) {
        return new BaseImageCatalogItem(b.name(), b.digest(), b.sizeBytes(), b.description(),
                parseLabels(b.labelsJson()), b.source(), b.license(), b.lastUpdated());
    }

    private Map<String, String> parseLabels(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return MAPPER.readValue(json, new TypeReference<>() {
            });
        } catch (Exception ex) {  // noqa: BLE001
            return Map.of();
        }
    }
}
