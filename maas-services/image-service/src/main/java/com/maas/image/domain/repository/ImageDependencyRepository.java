/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.repository;

import java.util.List;
import java.util.Map;

/** 镜像依赖注册仓储（M2-c，domain）。 */
public interface ImageDependencyRepository {

    /** 注册依赖。 */
    void record(Long tenantId, Long artifactId, Long buildId, Long specId, String specJson,
                String outputRepository, String outputTag, String baseRepository, String baseDigest);

    /** 指定底座仓库的依赖（按产物去重）。 */
    List<Map<String, Object>> listByBaseRepository(String repository);
}
