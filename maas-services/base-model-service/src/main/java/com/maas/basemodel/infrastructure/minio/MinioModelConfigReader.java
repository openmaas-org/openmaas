/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.infrastructure.minio;

import com.maas.basemodel.domain.port.ModelConfigReader;
import com.maas.common.minio.MinioTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * 从 MinIO 读取模型 config.json。
 *
 * <p>分层：infrastructure。读取失败降级返回 null（不阻断拉取完成流程）。</p>
 */
@Component
public class MinioModelConfigReader implements ModelConfigReader {

    private static final Logger log = LoggerFactory.getLogger(MinioModelConfigReader.class);

    private final MinioTemplate minioTemplate;

    public MinioModelConfigReader(MinioTemplate minioTemplate) {
        this.minioTemplate = minioTemplate;
    }

    @Override
    public String readConfig(String modelUri) {
        if (modelUri == null || modelUri.isBlank()) {
            return null;
        }
        try {
            String[] parsed = MinioTemplate.parseUri(modelUri);
            if (parsed == null || parsed.length < 2) {
                return null;
            }
            String prefix = parsed[1].endsWith("/") ? parsed[1] : parsed[1] + "/";
            String key = prefix + "config.json";
            try (InputStream in = minioTemplate.getObject(parsed[0], key)) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (Exception ex) {  // noqa: BLE001 - 无 config.json 或读取失败
            log.debug("[META EXTRACT] read config.json failed uri={}: {}", modelUri, ex.getMessage());
            return null;
        }
    }
}
