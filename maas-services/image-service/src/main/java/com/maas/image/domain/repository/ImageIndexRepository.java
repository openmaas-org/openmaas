/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/** 镜像产物索引仓储（M2-b，domain）。 */
public interface ImageIndexRepository {

    /** 产物元数据（归档用）。 */
    Map<String, Object> artifactMeta(Long artifactId);

    /** 写入/覆盖索引。 */
    void upsert(Long artifactId, Long tenantId, String role, String vendor, String repository, String tag,
                String digest, String platformsJson, Long sizeBytes, String manifestKey, String sbomKey,
                String scanKey, String metaKey, String disposition, int critical, int high, int medium, int low,
                OffsetDateTime builtAt);

    /** 检索总数。 */
    long count(String role, String tag, String disposition, String keyword);

    /** 检索。 */
    List<Map<String, Object>> list(String role, String tag, String disposition, String keyword,
                                   int limit, int offset);
}
