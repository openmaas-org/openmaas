/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.repository;

import com.maas.common.core.result.PageResult;
import com.maas.image.domain.entity.ImageSpec;

import java.util.Optional;

/** 镜像规约仓储（domain）。 */
public interface ImageSpecRepository {

    /** 按 ID。 */
    Optional<ImageSpec> findById(Long id);

    /** 按名称（租户内）。 */
    Optional<ImageSpec> findByName(String name);

    /** 保存。 */
    ImageSpec save(ImageSpec spec);

    /** 更新。 */
    void update(ImageSpec spec);

    /** 逻辑删除。 */
    void delete(Long id);

    /** 分页。 */
    PageResult<ImageSpec> page(String keyword, String sort, long page, long size);

    /** 全量（导出/迁移用）。 */
    java.util.List<ImageSpec> listAll();
}
